using System.Collections;
using System.Collections.Generic;
using UnityEngine;
using UnityEngine.AI;

/// Матч: люди и боты на острове, победа — «остался последним».
/// Три режима: одиночный (игрок и боты), хост по Wi-Fi (хост считает матч), клиент по Wi-Fi (только показывает).
public class MatchManager : MonoBehaviour
{
    public static MatchManager Instance { get; private set; }

    [SerializeField] private IslandBuilder island;
    [SerializeField] private SafeZone zone;
    [SerializeField] private ThirdPersonCamera cam;
    [SerializeField] private int botCount = 25;     // одиночный матч: по ТЗ 20–30 ботов

    // Расцветка формы: свой — зелёный камуфляж, живые соперники — чёрная форма, боты — песочная или чёрная
    private const string HumanTheme = "green";
    private const string RemoteTheme = "black";
    private static string BotTheme(int i) => i % 3 == 0 ? "black" : "tan";

    public ThirdPersonController Player { get; private set; }
    public readonly List<Health> Entities = new List<Health>();
    public bool Finished { get; private set; }
    public bool Spawned { get; private set; }
    /// Идёт заставка: управление и боты ждут
    public bool Intro { get; private set; }
    public int TotalPlayers => Entities.Count;
    public int Kills => Player != null ? Player.Health.Kills : 0;

    public int AliveCount
    {
        get
        {
            int n = 0;
            foreach (Health h in Entities)
                if (!h.IsDead) n++;
            return n;
        }
    }

    /// Центры посёлков: для подписей на карте
    public List<Vector3> Pois => island.PoiCenters;

    /// Место, где можно встать: в середине посёлка перекрёсток без домов. Если там занято — ближайшая точка высадки
    public Vector3 OpenGround(Vector3 near)
    {
        if (NavMesh.SamplePosition(near, out NavMeshHit hit, 15f, NavMesh.AllAreas) && hit.position.y < 0.4f) return hit.position;
        Vector3 best = near;
        float d = float.MaxValue;
        foreach (Vector3 s in island.SpawnPoints)
        {
            float k = (s - near).sqrMagnitude;
            if (k < d) { d = k; best = s; }
        }
        return best;
    }

    /// (победа, место) — для игрока на этом телефоне
    public event System.Action<bool, int> Ended;

    private static bool Networked => NetSession.Active;
    private static bool IsClient => NetSession.Active && !NetSession.IsHost;

    private NetMatch net;
    private bool awaitingInit;
    private bool resultShown;

    private void Awake()
    {
        Instance = this;
    }

    private void OnDestroy()
    {
        if (Instance == this) Instance = null;
    }

    private void Start()
    {
        if (cam == null) cam = FindObjectOfType<ThirdPersonCamera>();
        if (LootManager.Instance == null) gameObject.AddComponent<LootManager>();
        if (Networked) net = gameObject.AddComponent<NetMatch>();

        WorldArt.ApplyLighting();
        zone.Remote = IsClient;
        island.Build();
        // Остров у всех одинаковый, а высадка, лут и зона в каждом матче новые
        Random.InitState(System.Environment.TickCount);
        List<Vector3> spots = island.SpawnPoints;
        for (int i = spots.Count - 1; i > 0; i--)
        {
            int j = Random.Range(0, i + 1);
            (spots[i], spots[j]) = (spots[j], spots[i]);
        }
        zone.Begin(island.Center, island.Radius);

        if (IsClient)
        {
            awaitingInit = true;    // точки спавна и лут придут с хоста
            return;
        }

        LootManager.Instance.SpawnInitial(island);
        SpawnHostOrSolo();
        foreach (Health h in Entities) LootManager.Instance.SpawnStarter(h.transform.position);
        Spawned = true;
        if (net != null) net.BeginHost(island.SpawnPoints.GetRange(0, TotalPlayers).ToArray());
    }

    private void Update()
    {
        if (awaitingInit && NetSession.Init != null)
        {
            awaitingInit = false;
            SpawnClientWorld(NetSession.Init);
        }

        // Клиент по Wi-Fi: итог приходит с хоста в снимке своего состояния
        if (IsClient && !resultShown && Player != null && Player.Health.Place > 0)
        {
            resultShown = true;
            Ended?.Invoke(Player.Health.Won, Player.Health.Place);
        }
    }

    /// Хост и одиночный матч: создаёт всех участников
    private void SpawnHostOrSolo()
    {
        List<Vector3> spawns = island.SpawnPoints;
        int humans = Networked ? NetSession.Names.Length : 1;
        int bots = Networked ? NetSession.BotCount : botCount;
        int total = Mathf.Min(humans + bots, spawns.Count);
        if (total < humans + bots) Debug.LogWarning("Точек спавна меньше, чем участников матча");

        for (int i = 0; i < total; i++)
        {
            Quaternion rot = Quaternion.Euler(0f, Random.Range(0f, 360f), 0f);
            GameObject go;
            if (i == 0)
            {
                string playerName = Networked ? NetSession.Names[0] : "Игрок";
                go = CharacterFactory.Create(playerName, HumanTheme, CharacterRole.Player, spawns[i], rot);
                BindPlayer(go);
            }
            else if (i < humans)
            {
                go = CharacterFactory.Create(NetSession.Names[i], RemoteTheme, CharacterRole.NetHuman, spawns[i], rot);
            }
            else
            {
                go = CharacterFactory.Create("Бот " + i.ToString("00"), BotTheme(i), CharacterRole.Bot, spawns[i], rot);
            }
            Register(go.GetComponent<Health>());
        }
    }

    /// Клиент по Wi-Fi: создаёт персонажей и лут по данным хоста
    private void SpawnClientWorld(InitMsg init)
    {
        int humans = NetSession.Names.Length;
        int total = Mathf.Min(humans + NetSession.BotCount, init.spawns.Length);

        for (int i = 0; i < total; i++)
        {
            GameObject go;
            if (i == NetSession.You)
            {
                go = CharacterFactory.Create(NetSession.Names[i], HumanTheme, CharacterRole.Player, init.spawns[i], Quaternion.identity);
                BindPlayer(go);
            }
            else if (i < humans)
            {
                go = CharacterFactory.Create(NetSession.Names[i], RemoteTheme, CharacterRole.Visual, init.spawns[i], Quaternion.identity);
            }
            else
            {
                go = CharacterFactory.Create("Бот " + i.ToString("00"), BotTheme(i), CharacterRole.Visual, init.spawns[i], Quaternion.identity);
            }
            Entities.Add(go.GetComponent<Health>());
        }

        if (init.loot != null)
            foreach (LootEntry e in init.loot) LootManager.Instance.SpawnNet(e);

        Spawned = true;
    }

    /// Заставка перед матчем: облёт ближайшей точки и посадка в глаза бойца
    private IEnumerator PlayIntro()
    {
        Cinematics cine = cam.GetComponent<Cinematics>();
        if (cine == null) yield break;
        Intro = true;
        Vector3 poi = Vector3.zero;
        float best = float.MaxValue;
        foreach (Vector3 c in island.PoiCenters)
        {
            float d = (c - Player.transform.position).sqrMagnitude;
            if (d < best) { best = d; poi = c; }
        }
        // Боец смотрит в сторону ближайшей точки интереса
        Vector3 look = poi - Player.transform.position;
        look.y = 0f;
        if (look.sqrMagnitude > 1f) Player.transform.rotation = Quaternion.LookRotation(look);
        yield return cine.Intro(Player.transform, poi);
        Intro = false;
        Sfx.Ambient("wind", 0.30f);
        Sfx.Music("music_match", 0.6f, true, 5f);
    }

    private void OnMatchEnded(bool won, int place)
    {
        SoldierModel model = Player.GetComponent<SoldierModel>();
        if (!won && model != null) model.Die();
        Cinematics cine = cam.GetComponent<Cinematics>();
        if (cine != null) cine.StartCoroutine(cine.Finale(Player.transform, won));
    }

    private void BindPlayer(GameObject playerGo)
    {
        Player = playerGo.GetComponent<ThirdPersonController>();
        cam.Target = playerGo.transform;
        cam.Controller = Player;
        playerGo.GetComponent<PlayerShooter>().ShotCamera = cam.Cam;
        TouchInput.Instance.Player = Player;
        if (cam.GetComponent<Cinematics>() == null) cam.gameObject.AddComponent<Cinematics>();
        Ended += OnMatchEnded;
        StartCoroutine(PlayIntro());
    }

    private void Register(Health h)
    {
        Entities.Add(h);
        h.Died += OnEntityDied;
    }

    /// Вызывается сетевым слоем клиента, когда хост сообщил, что матч закончен
    public void SetFinished(bool value)
    {
        Finished = value;
    }

    private void OnEntityDied(Health dead)
    {
        if (Finished) return;

        if (dead.LastAttacker != null && dead.LastAttacker != dead)
            dead.LastAttacker.Kills++;

        if (dead.IsHuman) dead.Place = AliveCount + 1;
        if (dead == Player.Health) Ended?.Invoke(false, dead.Place);

        // Боец падает и остаётся лежать; позже SoldierModel убирает тело
        if (dead.TryGetComponent(out SoldierModel body)) body.Die();

        if (AliveCount == 1)
        {
            foreach (Health h in Entities)
            {
                if (h.IsDead) continue;
                if (h.IsHuman)
                {
                    h.Place = 1;
                    h.Won = true;
                    if (h == Player.Health) Ended?.Invoke(true, 1);
                }
                break;
            }
            Finished = true;
        }
        else if (!AnyHumanAlive())
        {
            Finished = true;
        }
    }

    private bool AnyHumanAlive()
    {
        foreach (Health h in Entities)
            if (h.IsHuman && !h.IsDead) return true;
        return false;
    }
}
