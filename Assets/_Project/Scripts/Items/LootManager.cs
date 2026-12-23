using System.Collections.Generic;
using UnityEngine;
using UnityEngine.AI;

/// Лут на карте: спавн в начале матча, падение вещей умерших, поиск ближайшего предмета.
/// На хосте по Wi-Fi спавн и события рассылаются клиентам; на клиенте лут создаётся через SpawnNet.
public class LootManager : MonoBehaviour
{
    public static LootManager Instance { get; private set; }

    [SerializeField] private int fieldItems = 34;

    /// Появился предмет (нужно сети, чтобы разослать его)
    public event System.Action<ItemPickup> Spawned;
    /// Предмет подобран или уничтожен; аргумент — Id
    public event System.Action<int> Removed;
    /// Изменилось количество (частичный подбор патронов)
    public event System.Action<ItemPickup> Updated;

    private readonly List<ItemPickup> pickups = new List<ItemPickup>();
    private int nextId;

    public IReadOnlyList<ItemPickup> All => pickups;

    private void Awake() => Instance = this;

    private void OnDestroy()
    {
        if (Instance == this) Instance = null;
    }

    /// Начало матча: у дверей и стен домов, у контейнеров и немного в поле
    public void SpawnInitial(IslandBuilder island)
    {
        foreach (Vector3 p in island.LootPoints)
            if (Random.value < 0.72f) SpawnRandomAt(p, 1.6f);
        for (int i = 0; i < fieldItems; i++)
            SpawnRandomAt(island.RandomLandPoint(), 5f);
    }

    /// Оружие и патроны к нему в нескольких шагах от места высадки: никто не начинает бой с одним пистолетом
    public void SpawnStarter(Vector3 spawn)
    {
        ItemDef def = RandomWeapon(false);
        float a = Random.Range(0f, Mathf.PI * 2f);
        for (int i = 0; i < 8; i++, a += Mathf.PI / 4f)
        {
            if (!Ground(spawn + new Vector3(Mathf.Cos(a), 0f, Mathf.Sin(a)) * 3.4f, 1f, out Vector3 p)) continue;
            SpawnWeapon(def, RandomGrade(), p);
            return;
        }
    }

    private void SpawnWeapon(ItemDef def, Rarity grade, Vector3 p)
    {
        Spawn(new ItemInstance(def, grade), p);
        ItemDef ammo = System.Array.Find(ItemCatalog.Ammo, x => x.AmmoType == def.Stats.AmmoType);
        float a = Random.Range(0f, Mathf.PI * 2f);
        for (int i = 0; i < 2; i++)
        {
            Vector3 side = new Vector3(Mathf.Cos(a + i * 2.2f), 0f, Mathf.Sin(a + i * 2.2f)) * 0.95f;
            if (Ground(p + side, 0.6f, out Vector3 q)) Spawn(new ItemInstance(ammo, Rarity.Common, ammo.BoxSize), q);
        }
    }

    /// Вещь падает рядом с точкой (замена оружия)
    public void Drop(ItemInstance item, Vector3 position)
    {
        if (item == null) return;
        Vector2 o = Random.insideUnitCircle.normalized * Random.Range(0.7f, 1.1f);
        DropAt(item, position + new Vector3(o.x, 0f, o.y), position);
    }

    /// Вещи погибшего раскладываются кругом, чтобы каждую было видно и можно было взять отдельно
    public void DropRing(List<ItemInstance> items, Vector3 position)
    {
        float turn = Random.Range(0f, Mathf.PI * 2f);
        for (int i = 0; i < items.Count; i++)
        {
            bool inner = i < 6;
            int n = inner ? Mathf.Min(6, items.Count) : items.Count - 6;
            float a = turn + Mathf.PI * 2f * (inner ? i : i - 6 + 0.5f) / n;
            DropAt(items[i], position + new Vector3(Mathf.Cos(a), 0f, Mathf.Sin(a)) * (inner ? 1.05f : 1.95f), position);
        }
    }

    private void DropAt(ItemInstance item, Vector3 p, Vector3 from)
    {
        // Стена между бойцом и точкой: вещь остаётся с этой стороны
        Vector3 d = p - from;
        if (Physics.Raycast(from + Vector3.up * 0.5f, d.normalized, out RaycastHit wall, d.magnitude + 0.2f, ~0, QueryTriggerInteraction.Ignore)
            && wall.collider.GetComponentInParent<Health>() == null)
            p = from + d.normalized * Mathf.Max(0f, wall.distance - 0.35f);
        Spawn(item, Settle(p));
    }

    /// Точная высота под точкой: сетка NavMesh грубая, по ней вещи висели над землёй
    private static Vector3 Settle(Vector3 p)
    {
        float best = float.MaxValue;
        Vector3 at = new Vector3(p.x, 0f, p.z);
        foreach (RaycastHit h in Physics.RaycastAll(p + Vector3.up * 1.2f, Vector3.down, 12f, ~0, QueryTriggerInteraction.Ignore))
        {
            if (h.distance >= best || h.collider.GetComponentInParent<Health>() != null) continue;
            best = h.distance;
            at = h.point;
        }
        return at;
    }

    /// Проходимое место на земле, а не на крыше дома, контейнере или ящике
    private static bool Ground(Vector3 approx, float radius, out Vector3 p)
    {
        approx.y = 0f;
        p = approx;
        if (!NavMesh.SamplePosition(approx, out NavMeshHit hit, radius, NavMesh.AllAreas)) return false;
        p = Settle(hit.position);
        return p.y < 0.2f;
    }

    /// Создаёт предмет на земле. groundPosition — точка на земле; id задаётся только при сетевом создании.
    public ItemPickup Spawn(ItemInstance item, Vector3 groundPosition, int id = -1)
    {
        var go = new GameObject("Предмет");
        go.transform.position = groundPosition + Vector3.up * 0.25f;
        go.AddComponent<LootGlow>().Build(item);

        ItemPickup pickup = go.AddComponent<ItemPickup>();
        pickup.Id = id >= 0 ? id : nextId++;
        pickup.Init(item);
        pickups.Add(pickup);
        Spawned?.Invoke(pickup);
        return pickup;
    }

    /// Клиент по Wi-Fi: предмет из списка хоста (повторный вызов с тем же Id ничего не делает)
    public void SpawnNet(LootEntry e)
    {
        if (e == null || Find(e.id) != null) return;
        ItemDef def = ItemCatalog.ById(e.def);
        if (def == null) return;
        var item = new ItemInstance(def, (Rarity)e.grade, e.count) { Mag = e.mag };
        Spawn(item, new Vector3(e.x, e.y, e.z), e.id);
    }

    public void Remove(ItemPickup pickup)
    {
        if (pickup == null) return;
        pickups.Remove(pickup);
        Removed?.Invoke(pickup.Id);
        Destroy(pickup.gameObject);
    }

    public void RemoveById(int id)
    {
        ItemPickup p = Find(id);
        if (p != null) Remove(p);
    }

    public void NotifyUpdated(ItemPickup pickup) => Updated?.Invoke(pickup);

    public void UpdateCount(int id, int count)
    {
        ItemPickup p = Find(id);
        if (p == null) return;
        p.Item.Count = count;
        p.Refresh();
    }

    public ItemPickup Find(int id)
    {
        foreach (ItemPickup p in pickups)
            if (p.Id == id) return p;
        return null;
    }

    /// Ближайший предмет в радиусе на том же уровне, с необязательным фильтром. Для ботов и автоподбора
    public ItemPickup Nearest(Vector3 position, float range, System.Predicate<ItemPickup> filter = null)
    {
        ItemPickup best = null;
        float bestSq = range * range;
        foreach (ItemPickup p in pickups)
        {
            if (filter != null && !filter(p)) continue;
            Vector3 d = p.transform.position - position;
            if (Mathf.Abs(d.y) > MaxStep) continue;      // этажом выше или на крыше
            d.y = 0f;
            float sq = d.sqrMagnitude;
            if (sq <= bestSq)
            {
                bestSq = sq;
                best = p;
            }
        }
        return best;
    }

    private const float Reach = 3.2f;      // дотянуться, метров
    private ItemPickup focus;
    private int focusFrame = -1;

    /// Предмет, на который смотрит игрок: его показывает подсказка и берёт кнопка. Ближние к прицелу важнее ближних к ногам
    public ItemPickup InSight(Transform player)
    {
        if (focusFrame == Time.frameCount) return focus;
        focusFrame = Time.frameCount;
        focus = null;
        if (view == null) view = FindObjectOfType<ThirdPersonCamera>();
        if (view == null || view.Target != player) return focus = Nearest(player.position, Reach);
        Vector3 eye = view.EyePosition, dir = view.LookRotation * Vector3.forward;
        float best = float.MaxValue;
        foreach (ItemPickup p in pickups)
        {
            Vector3 at = p.transform.position, flat = at - player.position;
            if (Mathf.Abs(flat.y) > MaxStep) continue;
            flat.y = 0f;
            float d = flat.magnitude;
            if (d > Reach) continue;
            float angle = Vector3.Angle(dir, at - eye);
            // Вещи под ногами видны краем глаза; дальние надо навести
            if (angle > Mathf.Lerp(75f, 38f, d / Reach) && d > 0.9f) continue;
            float score = angle + d * 7f;
            if (score >= best || Blocked(eye, at)) continue;
            best = score;
            focus = p;
        }
        return focus;
    }

    private ThirdPersonCamera view;
    private const float MaxStep = 1.7f;

    /// Между глазами и предметом стена, ящик или забор
    private static bool Blocked(Vector3 eye, Vector3 at)
    {
        Vector3 d = at - eye;
        foreach (RaycastHit h in Physics.RaycastAll(eye, d.normalized, d.magnitude - 0.1f, ~0, QueryTriggerInteraction.Ignore))
            if (h.collider.GetComponentInParent<Health>() == null) return true;
        return false;
    }

    private void SpawnRandomAt(Vector3 approx, float radius)
    {
        if (!Ground(approx, radius, out Vector3 p)) return;
        if (Nearest(p, 0.9f) != null) return;
        ItemDef def = RandomDef();
        if (def.Kind == ItemKind.Weapon) SpawnWeapon(def, RandomGrade(), p);
        else Spawn(new ItemInstance(def, RandomGrade(), def.BoxSize), p);
    }

    /// Автомат 42 %, дробовик 25 %, винтовка 21 %, пистолет 12 % (он и так есть у каждого)
    private static ItemDef RandomWeapon(bool pistol)
    {
        float r = Random.value * (pistol ? 1f : 0.88f);
        return r < 0.42f ? ItemCatalog.Rifle : r < 0.67f ? ItemCatalog.Shotgun : r < 0.88f ? ItemCatalog.Sniper : ItemCatalog.Pistol;
    }

    /// Категории: оружие с патронами 34 %, патроны 18 %, аптечки 11 %, бинты 15 %, жилеты 11 %, шлемы 11 %
    private static ItemDef RandomDef()
    {
        float r = Random.value;
        if (r < 0.34f) return RandomWeapon(true);
        if (r < 0.52f) return ItemCatalog.Ammo[Random.Range(0, ItemCatalog.Ammo.Length)];
        if (r < 0.63f) return ItemCatalog.Medkit;
        if (r < 0.78f) return ItemCatalog.Bandage;
        return r < 0.89f ? ItemCatalog.Vest : ItemCatalog.Helmet;
    }

    /// Редкость: обычный 60 %, редкий 30 %, эпический 10 %
    private static Rarity RandomGrade()
    {
        float r = Random.value;
        if (r < 0.6f) return Rarity.Common;
        return r < 0.9f ? Rarity.Rare : Rarity.Epic;
    }
}
