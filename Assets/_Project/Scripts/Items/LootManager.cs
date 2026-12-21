using System.Collections.Generic;
using UnityEngine;
using UnityEngine.AI;

/// Лут на карте: спавн в начале матча, падение вещей умерших, поиск ближайшего предмета.
/// На хосте по Wi-Fi спавн и события рассылаются клиентам; на клиенте лут создаётся через SpawnNet.
public class LootManager : MonoBehaviour
{
    public static LootManager Instance { get; private set; }

    [SerializeField] private int itemsPerPoi = 8;
    [SerializeField] private int fieldItems = 60;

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

    /// Начало матча: по нескольку предметов у каждой точки интереса и разбросанные по полю
    public void SpawnInitial(IslandBuilder island)
    {
        foreach (Vector3 poi in island.PoiCenters)
        {
            for (int i = 0; i < itemsPerPoi; i++)
            {
                Vector2 o = Random.insideUnitCircle * 30f;
                SpawnRandomAt(poi + new Vector3(o.x, 0f, o.y));
            }
        }
        for (int i = 0; i < fieldItems; i++)
            SpawnRandomAt(island.RandomLandPoint());
    }

    /// Вещь падает рядом с точкой (смерть персонажа, замена оружия)
    public void Drop(ItemInstance item, Vector3 position)
    {
        if (item == null) return;
        Vector2 o = Random.insideUnitCircle * 1.2f;
        Vector3 p = position + new Vector3(o.x, 0f, o.y);
        if (NavMesh.SamplePosition(p, out NavMeshHit hit, 3f, NavMesh.AllAreas)) p = hit.position;
        Spawn(item, p);
    }

    /// Создаёт предмет на земле. groundPosition — точка на земле; id задаётся только при сетевом создании.
    public ItemPickup Spawn(ItemInstance item, Vector3 groundPosition, int id = -1)
    {
        GameObject go = GameObject.CreatePrimitive(PrimitiveType.Cube);
        go.transform.position = groundPosition + Vector3.up * 0.25f;
        go.transform.localScale = Vector3.one * 0.5f;
        go.GetComponent<Collider>().enabled = false;      // не мешает ходьбе и лучам
        CharacterFactory.Paint(go, (item.IsWeapon || item.IsArmor) ? item.GradeColor : item.Def.Tint);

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

    /// Ближайший предмет в радиусе (по плоскости XZ), с необязательным фильтром
    public ItemPickup Nearest(Vector3 position, float range, System.Predicate<ItemPickup> filter = null)
    {
        ItemPickup best = null;
        float bestSq = range * range;
        foreach (ItemPickup p in pickups)
        {
            if (filter != null && !filter(p)) continue;
            Vector3 d = p.transform.position - position;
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

    public ItemPickup NearestAmmo(Vector3 position, float range) =>
        Nearest(position, range, p => p.Item.IsAmmo);

    private void SpawnRandomAt(Vector3 approx)
    {
        if (!NavMesh.SamplePosition(approx, out NavMeshHit hit, 5f, NavMesh.AllAreas)) return;
        ItemDef def = RandomDef();
        Spawn(new ItemInstance(def, RandomGrade(), def.BoxSize), hit.position);
    }

    /// Категории: оружие 25 %, патроны 30 %, аптечки 10 %, бинты 15 %, жилеты 10 %, шлемы 10 %
    private static ItemDef RandomDef()
    {
        float r = Random.value;
        if (r < 0.25f) return ItemCatalog.Weapons[Random.Range(0, ItemCatalog.Weapons.Length)];
        if (r < 0.55f) return ItemCatalog.Ammo[Random.Range(0, ItemCatalog.Ammo.Length)];
        if (r < 0.65f) return ItemCatalog.Medkit;
        if (r < 0.80f) return ItemCatalog.Bandage;
        if (r < 0.90f) return ItemCatalog.Vest;
        return ItemCatalog.Helmet;
    }

    /// Редкость: обычный 60 %, редкий 30 %, эпический 10 %
    private static Rarity RandomGrade()
    {
        float r = Random.value;
        if (r < 0.6f) return Rarity.Common;
        return r < 0.9f ? Rarity.Rare : Rarity.Epic;
    }
}
