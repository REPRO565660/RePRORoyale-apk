using System.Collections.Generic;
using UnityEngine;

/// Сетевая часть матча. Хост: рассылает мир, состояние людей и события лута, принимает действия людей.
/// Клиент: шлёт своё положение, применяет мир, своё состояние и события лута.
/// Добавляется к MatchManager сам, если матч сетевой.
public class NetMatch : MonoBehaviour
{
    private const float SnapshotInterval = 0.1f;   // мир 10 раз в секунду
    private const float InputInterval = 0.066f;    // своё положение около 15 раз в секунду
    private const float PickupReach = 4f;          // дальше не подберёшь (проверка на хосте)

    private MatchManager match;
    private LootManager loot;
    private bool isHost;
    private float nextSnapshot;
    private float nextInput;
    private WorldMsg lastWorld;
    private SelfMsg lastSelf;

    private void Awake()
    {
        match = GetComponent<MatchManager>();
        loot = LootManager.Instance;
        isHost = NetSession.IsHost;
    }

    private void OnDestroy()
    {
        if (!isHost) return;
        NetRoot net = NetRoot.Instance;
        if (net != null && net.Host != null)
        {
            net.Host.MatchMessage -= OnPeerMessage;
            net.Host.PeerLeft -= OnPeerLeft;
        }
        if (loot != null)
        {
            loot.Spawned -= OnLootSpawned;
            loot.Removed -= OnLootRemoved;
            loot.Updated -= OnLootUpdated;
        }
    }

    /// Хост: после спавна отправляет всем точки спавна и весь лут, дальше — только изменения
    public void BeginHost(Vector3[] spawns)
    {
        LanHost host = NetRoot.Instance.Host;
        host.MatchMessage += OnPeerMessage;
        host.PeerLeft += OnPeerLeft;
        loot.Spawned += OnLootSpawned;
        loot.Removed += OnLootRemoved;
        loot.Updated += OnLootUpdated;

        var entries = new List<LootEntry>(loot.All.Count);
        foreach (ItemPickup p in loot.All) entries.Add(ToEntry(p));
        host.Broadcast("init", new InitMsg { spawns = spawns, loot = entries.ToArray() });
    }

    private void Update()
    {
        if (match == null || !match.Spawned) return;
        if (isHost) HostTick();
        else ClientTick();
    }

    // ---- Хост ----

    private void HostTick()
    {
        if (Time.time < nextSnapshot) return;
        nextSnapshot = Time.time + SnapshotInterval;

        LanHost host = NetRoot.Instance.Host;
        if (host == null) return;
        host.Broadcast("world", BuildWorld());
        foreach (LanHost.Peer p in host.Peers)
        {
            if (!p.InMatch || p.Conn == null) continue;
            if (p.EntityIndex <= 0 || p.EntityIndex >= match.Entities.Count) continue;
            p.Conn.Send("self", BuildSelf(p.EntityIndex));
        }
    }

    private WorldMsg BuildWorld()
    {
        SafeZone zone = SafeZone.Instance;
        var w = new WorldMsg
        {
            zx = zone.Center.x,
            zz = zone.Center.z,
            zr = zone.Radius,
            zt = zone.TimeLeft,
            zp = zone.PhaseNumber,
            nx = zone.NextCenter.x,
            nz = zone.NextCenter.z,
            nr = zone.NextRadius,
        };
        var list = new EntityState[match.Entities.Count];
        for (int i = 0; i < list.Length; i++)
        {
            Health h = match.Entities[i];
            Vector3 p = h.transform.position;
            Weapon weapon = h.GetComponent<Weapon>();
            list[i] = new EntityState
            {
                i = i, x = p.x, y = p.y, z = p.z,
                r = h.transform.eulerAngles.y,
                a = !h.IsDead,
                c = h.AimHeight < 1f,
                k = h.LastAttacker != null ? match.Entities.IndexOf(h.LastAttacker) : -1,
                h = h.CurrentHealth,
                w = weapon != null && weapon.Item != null ? weapon.Item.Def.Id : "",
                s = weapon != null ? weapon.ShotCount : 0,
            };
        }
        w.e = list;
        return w;
    }

    private SelfMsg BuildSelf(int index)
    {
        Health h = match.Entities[index];
        Inventory inv = h.GetComponent<Inventory>();
        Weapon weapon = h.GetComponent<Weapon>();

        var s = new SelfMsg
        {
            hp = h.CurrentHealth,
            by = h.LastAttacker != null ? match.Entities.IndexOf(h.LastAttacker) : -1,
            vestHp = h.CurrentVest,
            helmetHp = h.CurrentHelmet,
            kills = h.Kills,
            place = h.Place,
            won = h.Won,
            matchOver = match.Finished,
            reloading = weapon.IsReloading,
            isUsing = inv.IsUsing,
            active = inv.ActiveSlot,
            weapons = new ItemMsg[inv.Weapons.Length],
            backpack = new ItemMsg[inv.Backpack.Count],
            vest = ToMsg(inv.Vest),
            helmet = ToMsg(inv.Helmet),
        };
        for (int i = 0; i < inv.Weapons.Length; i++) s.weapons[i] = ToMsg(inv.Weapons[i]);
        for (int i = 0; i < inv.Backpack.Count; i++) s.backpack[i] = ToMsg(inv.Backpack[i]);
        return s;
    }

    private void OnPeerMessage(LanHost.Peer peer, Envelope env)
    {
        int index = peer.EntityIndex;
        if (index <= 0 || index >= match.Entities.Count) return;
        Health h = match.Entities[index];
        if (h.IsDead) return;

        switch (env.t)
        {
            case "input":
            {
                InputMsg m = JsonUtility.FromJson<InputMsg>(env.j);
                if (h.TryGetComponent(out NetAvatar avatar)) avatar.SetInput(new Vector3(m.x, m.y, m.z), m.yaw, m.crouch);
                break;
            }
            case "shot":
            {
                ShotMsg s = JsonUtility.FromJson<ShotMsg>(env.j);
                Vector3 dir = new Vector3(s.dx, s.dy, s.dz);
                if (dir.sqrMagnitude > 0.0001f)
                {
                    Weapon gun = h.GetComponent<Weapon>();
                    gun.Precise = s.aim;
                    gun.TryFire(new Ray(new Vector3(s.ox, s.oy, s.oz), dir.normalized), h, 0.25f);
                }
                break;
            }
            case "cmd":
                HandleCommand(h, JsonUtility.FromJson<CmdMsg>(env.j));
                break;
        }
    }

    private void HandleCommand(Health h, CmdMsg c)
    {
        Inventory inv = h.GetComponent<Inventory>();
        switch (c.kind)
        {
            case "switch":
                inv.SwitchWeapon();
                break;
            case "use":
                inv.UseBackpack(c.value);
                break;
            case "reload":
                h.GetComponent<Weapon>().Reload();
                break;
            case "pickup":
            {
                ItemPickup p = loot.Find(c.value);
                if (p == null) break;
                Vector3 d = p.transform.position - h.transform.position;
                d.y = 0f;
                if (d.sqrMagnitude <= PickupReach * PickupReach) inv.TryPick(p);
                break;
            }
        }
    }

    /// Человек отключился: его персонаж выбывает, матч продолжается
    private void OnPeerLeft(int index)
    {
        if (index <= 0 || index >= match.Entities.Count) return;
        Health h = match.Entities[index];
        if (!h.IsDead) h.TakeDamage(100000f, BodyPart.Chest, null);
    }

    private void OnLootSpawned(ItemPickup p) => BroadcastLoot(new LootEventMsg { kind = "add", loot = ToEntry(p) });

    private void OnLootRemoved(int id) => BroadcastLoot(new LootEventMsg { kind = "del", id = id });

    private void OnLootUpdated(ItemPickup p) => BroadcastLoot(new LootEventMsg { kind = "upd", id = p.Id, count = p.Item.Count });

    private static void BroadcastLoot(LootEventMsg m)
    {
        LanHost host = NetRoot.Instance != null ? NetRoot.Instance.Host : null;
        if (host != null) host.Broadcast("loot", m);
    }

    // ---- Клиент ----

    private void ClientTick()
    {
        ThirdPersonController me = match.Player;
        if (me != null && Time.time >= nextInput)
        {
            nextInput = Time.time + InputInterval;
            Vector3 p = me.transform.position;
            NetRoot.SendToHost("input", new InputMsg { x = p.x, y = p.y, z = p.z, yaw = me.transform.eulerAngles.y, crouch = me.IsCrouching });
        }

        WorldMsg world = NetSession.World;
        if (world != null && world != lastWorld)
        {
            lastWorld = world;
            ApplyWorld(world);
        }

        while (NetSession.LootEvents.Count > 0) ApplyLoot(NetSession.LootEvents.Dequeue());

        SelfMsg self = NetSession.Self;
        if (self != null && self != lastSelf)
        {
            lastSelf = self;
            ApplySelf(self);
        }
    }

    private void ApplyWorld(WorldMsg w)
    {
        if (SafeZone.Instance != null)
            SafeZone.Instance.ApplyNet(new Vector3(w.zx, 0f, w.zz), w.zr, w.zp, w.zt, new Vector3(w.nx, 0f, w.nz), w.nr);

        if (w.e == null) return;
        foreach (EntityState e in w.e)
        {
            if (e.i < 0 || e.i >= match.Entities.Count || e.i == NetSession.You) continue;
            Health h = match.Entities[e.i];
            h.SetNetHp(e.h, Who(e.k));
            if (h.TryGetComponent(out RemoteVisual v)) v.SetState(new Vector3(e.x, e.y, e.z), e.r, e.a, e.w, e.s, e.c);
        }
    }

    private Health Who(int i) => i >= 0 && i < match.Entities.Count ? match.Entities[i] : null;

    private void ApplySelf(SelfMsg s)
    {
        Health h = match.Player.Health;
        h.ApplyNet(s.hp, s.vestHp, s.helmetHp, s.kills, s.place, s.won, Who(s.by));

        var weapons = new ItemInstance[s.weapons.Length];
        for (int i = 0; i < weapons.Length; i++) weapons[i] = FromMsg(s.weapons[i]);

        var backpack = new List<ItemInstance>(s.backpack.Length);
        foreach (ItemMsg m in s.backpack)
        {
            ItemInstance it = FromMsg(m);
            if (it != null) backpack.Add(it);
        }

        h.GetComponent<Inventory>().ApplyNetState(weapons, backpack, FromMsg(s.vest), FromMsg(s.helmet),
            s.active, s.isUsing, s.reloading);
        match.SetFinished(s.matchOver);
    }

    private void ApplyLoot(LootEventMsg m)
    {
        switch (m.kind)
        {
            case "add": loot.SpawnNet(m.loot); break;
            case "del": loot.RemoveById(m.id); break;
            case "upd": loot.UpdateCount(m.id, m.count); break;
        }
    }

    // ---- Преобразования ----

    public static LootEntry ToEntry(ItemPickup p)
    {
        Vector3 g = p.transform.position - Vector3.up * 0.25f;   // Spawn поднимает куб на 0.25
        return new LootEntry
        {
            id = p.Id, x = g.x, y = g.y, z = g.z,
            def = p.Item.Def.Id, grade = (int)p.Item.Grade, count = p.Item.Count, mag = p.Item.Mag,
        };
    }

    private static ItemMsg ToMsg(ItemInstance it)
    {
        if (it == null) return new ItemMsg { def = "" };
        return new ItemMsg { def = it.Def.Id, grade = (int)it.Grade, count = it.Count, mag = it.Mag };
    }

    private static ItemInstance FromMsg(ItemMsg m)
    {
        if (m == null || string.IsNullOrEmpty(m.def)) return null;
        ItemDef def = ItemCatalog.ById(m.def);
        if (def == null) return null;
        return new ItemInstance(def, (Rarity)m.grade, m.count) { Mag = m.mag };
    }
}
