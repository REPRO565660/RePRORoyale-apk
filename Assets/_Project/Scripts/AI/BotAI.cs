using UnityEngine;
using UnityEngine.AI;

/// Бот на NavMesh. Приоритеты: вернуться в зону → лечиться или надеть броню → бой с видимым врагом →
/// подобрать предмет → бродить в зоне. Цели — любые живые участники (каждый сам за себя).
[RequireComponent(typeof(NavMeshAgent))]
public class BotAI : MonoBehaviour
{
    [SerializeField] private float viewDistance = 35f;
    [SerializeField] private float engageDistance = 25f;     // ближе — останавливается и стреляет
    [SerializeField] private float aimErrorDegrees = 4f;     // боты стреляют не идеально
    [SerializeField] private float lootRange = 40f;          // на каком расстоянии бот замечает предмет
    [SerializeField] private float pickRange = 1.6f;         // на каком расстоянии подбирает
    [SerializeField] private float healBelow = 50f;          // лечится, когда здоровья меньше
    [SerializeField] private float lootRetryDelay = 8f;      // после неудачного подбора ждёт столько

    private NavMeshAgent agent;
    private Health self;
    private Weapon weapon;
    private Inventory inventory;
    private Health target;
    private ItemPickup lootTarget;
    private float nextRetarget;
    private float nextRoam;
    private float nextMove;
    private float nextLootSearch;
    private float nextStrafe;
    private float burstUntil;
    private float pauseUntil;
    private SoldierModel model;

    private void Awake()
    {
        agent = GetComponent<NavMeshAgent>();
        self = GetComponent<Health>();
        weapon = GetComponent<Weapon>();
        inventory = GetComponent<Inventory>();
    }

    private void Update()
    {
        MatchManager match = MatchManager.Instance;
        SafeZone zone = SafeZone.Instance;
        if (self.IsDead || match == null || zone == null || match.Finished || match.Intro)
        {
            if (agent.isOnNavMesh) agent.isStopped = true;
            return;
        }
        if (!agent.isOnNavMesh)
        {
            // Сошёл с сетки проходимости: вернуть, иначе каждый кадр — ошибка навигации
            if (NavMesh.SamplePosition(transform.position, out NavMeshHit back, 8f, NavMesh.AllAreas)) agent.Warp(back.position);
            return;
        }
        if (model == null) model = GetComponent<SoldierModel>();
        model.Aiming = target != null;
        agent.updateRotation = target == null;
        agent.speed = target != null ? 2.6f : 4.2f;
        agent.isStopped = false;

        if (target != null && target.IsDead) target = null;
        if (Time.time >= nextRetarget)
        {
            nextRetarget = Time.time + 0.4f;
            target = DevMode.Peace ? null : FindTarget(match);
        }

        TryEquipArmor();
        if (weapon.Ammo <= 0 && weapon.Reserve <= 0) TakeLoadedWeapon();

        // Вне зоны — приоритет: спешим внутрь
        if (!zone.Contains(transform.position))
        {
            lootTarget = null;
            MoveTo(zone.Center);
            return;
        }

        if (target != null)
        {
            float dist = Vector3.Distance(transform.position, target.transform.position);
            FaceTowards(target.transform.position);
            Vector3 to = target.transform.position + Vector3.up * target.AimHeight - (transform.position + Vector3.up * 1.5f);
            model.Pitch = -Mathf.Atan2(to.y, new Vector2(to.x, to.z).magnitude) * Mathf.Rad2Deg;
            if (dist > engageDistance)
            {
                MoveTo(target.transform.position);
            }
            else
            {
                Strafe(dist);
                Shoot();
            }
            return;
        }

        // Врага не видно: стоит, пока лечится; если здоровья мало — лечится
        if (inventory.IsUsing)
        {
            agent.ResetPath();
            return;
        }
        if (self.CurrentHealth < healBelow && inventory.UseFirstHeal())
        {
            agent.ResetPath();
            return;
        }

        if (weapon.Ammo <= 0 && weapon.Reserve > 0) weapon.Reload();
        if (TryLoot()) return;
        Roam(zone);
    }

    /// Ближайший живой участник, которого видно (луч не упирается в стену или ящик)
    private Health FindTarget(MatchManager match)
    {
        Vector3 eye = transform.position + Vector3.up * 1.5f;
        Health best = null;
        float bestDist = viewDistance;

        foreach (Health h in match.Entities)
        {
            if (h == self || h.IsDead) continue;
            Vector3 to = h.transform.position + Vector3.up * h.AimHeight - eye;
            float d = to.magnitude;
            if (d > bestDist || d < 0.01f) continue;

            if (Sees(eye, to / d, d, h))
            {
                best = h;
                bestDist = d;
            }
        }
        return best;
    }

    private static readonly RaycastHit[] sight = new RaycastHit[24];

    /// Первое препятствие на пути взгляда — это цель? Свои зоны попаданий не мешают: они движутся вместе с телом
    private bool Sees(Vector3 eye, Vector3 dir, float dist, Health who)
    {
        int n = Physics.RaycastNonAlloc(eye, dir, sight, dist);
        float best = float.MaxValue;
        Health first = null;
        for (int i = 0; i < n; i++)
        {
            if (sight[i].distance >= best) continue;
            Health h = sight[i].collider.GetComponentInParent<Health>();
            if (h == self) continue;
            if (h == null && sight[i].collider.isTrigger) continue;     // предметы на земле
            best = sight[i].distance;
            first = h;
        }
        return first == who;
    }

    /// Патроны к этому оружию кончились: достаёт другое, для которого они есть
    private void TakeLoadedWeapon()
    {
        for (int i = 0; i < inventory.Weapons.Length; i++)
        {
            ItemInstance w = inventory.Weapons[i];
            if (w == null || i == inventory.ActiveSlot) continue;
            if (w.Mag <= 0 && inventory.CountAmmo(w.Def.Stats.AmmoType) <= 0) continue;
            inventory.SelectWeapon(i);
            return;
        }
    }

    private void Shoot()
    {
        if (inventory.IsUsing) return;      // во время лечения не стреляет
        if (Time.time < pauseUntil) return;
        if (Time.time > burstUntil)
        {
            // Очередь, потом пауза, чтобы выровнять ствол
            burstUntil = Time.time + Random.Range(0.9f, 1.7f);
            pauseUntil = Time.time + Random.Range(0.25f, 0.8f);
            return;
        }
        if (Vector3.Angle(transform.forward, target.transform.position - transform.position) > 25f) return;
        Vector3 eye = transform.position + Vector3.up * 1.5f;
        Vector3 aimPoint = target.transform.position + Vector3.up * target.AimHeight;
        Vector3 dir = (aimPoint - eye).normalized;
        dir = Quaternion.Euler(
            Random.Range(-aimErrorDegrees, aimErrorDegrees),
            Random.Range(-aimErrorDegrees, aimErrorDegrees), 0f) * dir;
        weapon.TryFire(new Ray(eye, dir), self);
    }

    /// Подбор предметов. true — бот идёт к предмету.
    private float lootGiveUp;

    private bool TryLoot()
    {
        LootManager loot = LootManager.Instance;
        if (loot == null) return false;

        // Оружие больше не нужно, если слоты заняты: иначе бот менял бы его на каждое найденное
        if (lootTarget != null && lootTarget.Item.IsWeapon && !inventory.HasFreeWeaponSlot)
            lootTarget = null;

        if (lootTarget == null)
        {
            if (Time.time < nextLootSearch) return false;
            nextLootSearch = Time.time + 0.5f;
            lootTarget = loot.Nearest(transform.position, lootRange,
                p => !p.Item.IsWeapon || inventory.HasFreeWeaponSlot);
            if (lootTarget == null) return false;
            lootGiveUp = Time.time + 25f;
        }
        if (Time.time > lootGiveUp)      // до вещи не дойти: не стоим возле неё весь матч
        {
            lootTarget = null;
            nextLootSearch = Time.time + lootRetryDelay * 3f;
            return false;
        }

        Vector3 d = lootTarget.transform.position - transform.position;
        d.y = 0f;
        if (d.sqrMagnitude <= pickRange * pickRange)
        {
            bool picked = inventory.TryPick(lootTarget);
            lootTarget = null;
            agent.ResetPath();
            if (!picked) nextLootSearch = Time.time + lootRetryDelay;
            return false;
        }

        MoveTo(lootTarget.transform.position);
        return true;
    }

    /// Надевает жилет или шлем из рюкзака, если слот пуст
    private void TryEquipArmor()
    {
        if (inventory.IsUsing) return;
        for (int i = 0; i < inventory.Backpack.Count; i++)
        {
            ItemInstance it = inventory.Backpack[i];
            if (!it.IsArmor) continue;
            bool slotFree = it.Kind == ItemKind.Vest ? inventory.Vest == null : inventory.Helmet == null;
            if (!slotFree) continue;
            inventory.UseBackpack(i);
            return;
        }
    }

    private void Roam(SafeZone zone)
    {
        if (agent.pathPending) return;
        if (agent.hasPath && agent.remainingDistance > 1f) return;
        if (Time.time < nextRoam) return;
        nextRoam = Time.time + 0.5f;

        Vector2 r = Random.insideUnitCircle * zone.Radius * 0.7f;
        Vector3 p = zone.Center + new Vector3(r.x, 0f, r.y);
        if (NavMesh.SamplePosition(p, out NavMeshHit hit, 10f, NavMesh.AllAreas))
            agent.SetDestination(hit.position);
    }

    /// Новый путь не чаще раза в 0.25 с: иначе 25 ботов пересчитывают маршрут каждый кадр
    private void MoveTo(Vector3 point)
    {
        if (Time.time < nextMove) return;
        nextMove = Time.time + 0.25f;
        agent.SetDestination(point);
    }

    /// В бою бот не стоит столбом: уходит в сторону, сближается или отступает
    private void Strafe(float dist)
    {
        if (Time.time < nextStrafe) return;
        nextStrafe = Time.time + Random.Range(0.8f, 1.9f);
        if (Random.value < 0.25f) { agent.ResetPath(); return; }
        Vector3 d = (target.transform.position - transform.position).normalized;
        Vector3 side = Vector3.Cross(Vector3.up, d) * (Random.value < 0.5f ? -1f : 1f);
        Vector3 p = transform.position + side * Random.Range(2f, 4.5f) + d * (dist > 14f ? 2.5f : dist < 6f ? -2.5f : 0f);
        if (NavMesh.SamplePosition(p, out NavMeshHit hit, 2f, NavMesh.AllAreas)) agent.SetDestination(hit.position);
    }

    private void FaceTowards(Vector3 point)
    {
        Vector3 d = point - transform.position;
        d.y = 0f;
        if (d.sqrMagnitude > 0.01f)
            transform.rotation = Quaternion.Slerp(transform.rotation, Quaternion.LookRotation(d), Time.deltaTime * 8f);
    }
}
