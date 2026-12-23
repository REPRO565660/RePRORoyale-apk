using System.Collections.Generic;
using Unity.AI.Navigation;
using UnityEngine;
using UnityEngine.AI;

/// Строит остров кодом: земля 1×1 км, 7 точек интереса, укрытия, лес, камни, точки спавна
/// и запечённый NavMesh. Seed фиксирован, поэтому карта одинакова на всех устройствах.
public class IslandBuilder : MonoBehaviour
{
    [SerializeField] private float size = 1000f;          // 1×1 км по ТЗ
    [SerializeField] private int seed = 2026;
    [SerializeField] private int obstacleCount = 140;
    [SerializeField] private int spawnCount = 40;
    [SerializeField] private float voxelSize = 0.4f;      // крупнее — быстрее запекается на телефоне

    public Vector3 Center => transform.position;
    public float Radius => size * 0.5f;
    public readonly List<Vector3> SpawnPoints = new List<Vector3>();
    public readonly List<Vector3> PoiCenters = new List<Vector3>();
    /// Где лежат вещи: у дверей и стен домов, у контейнеров
    public readonly List<Vector3> LootPoints = new List<Vector3>();

    private System.Random art;                                       // своя случайность: картинка не сбивает карту
    private readonly List<Vector4> taken = new List<Vector4>();      // занятые круги: x, z, радиус

    public static readonly string[] PoiNames = { "Посёлок", "Порт", "Завод", "Лес", "Ферма", "Маяк", "Карьер" };

    public void Build()
    {
        Random.InitState(seed);
        art = new System.Random(seed);
        ArtLib.Load();
        PoiCenters.Clear();
        LootPoints.Clear();
        taken.Clear();
        WorldArt.Built.Clear();
        MapArt.Marks.Clear();
        Roads.Clear();
        CreateGround();
        CreatePois();
        AddPoles();
        ScatterObstacles();
        AddCover();
        AddNature();
        BakeNavMesh();
        CollectSpawns();
        WorldArt.Ground(transform, size, PoiCenters, 11);
        MapArt.Build(size, PoiCenters);
        AddBorders();
        VillageArt.ForestRing(transform, size * 0.5f, seed);
        GrassField grass = gameObject.AddComponent<GrassField>();
        grass.Half = size * 0.5f - 4f;
        grass.Bare = PoiCenters;
        StaticBatchingUtility.Combine(WorldArt.Built.ToArray(), gameObject);
        WorldArt.Built.Clear();
    }

    private void CreateGround()
    {
        // Плоская основа для ходьбы; вид земли и холмы вокруг рисует WorldArt.Ground
        Solid(transform, "Земля", new Vector3(0f, -0.5f, 0f), Quaternion.identity, new Vector3(size, 1f, size));
    }

    private void CreatePois()
    {
        var centers = new List<Vector3>();
        for (int i = 0; i < PoiNames.Length; i++)
        {
            Vector3 c = Vector3.zero;
            for (int attempt = 0; attempt < 50; attempt++)
            {
                c = RandomPoint(Radius * 0.6f);
                bool farEnough = true;
                foreach (Vector3 other in centers)
                {
                    if (Vector3.Distance(other, c) < 120f) { farEnough = false; break; }
                }
                if (farEnough) break;
            }
            centers.Add(c);
            PoiCenters.Add(c);
        }
        Roads.Build(PoiCenters, size, art);

        for (int i = 0; i < PoiNames.Length; i++)
        {
            var poi = new GameObject(PoiNames[i]).transform;
            poi.SetParent(transform, false);
            poi.localPosition = PoiCenters[i];
            if (PoiNames[i] == "Лес") PlaceTrees(poi, 46);
            else PlaceHouses(poi, i);
        }
    }

    private static bool Industrial(int poi) => PoiNames[poi] == "Порт" || PoiNames[poi] == "Завод" || PoiNames[poi] == "Карьер";

    /// Дома стоят по обе стороны улицы, дверью к дороге; между ними заборы, на выезде — блокпост
    private void PlaceHouses(Transform poi, int index)
    {
        Vector3 c = PoiCenters[index];
        bool plant = Industrial(index);
        int limit = plant ? 7 : 11;
        foreach (Vector3 dir in Roads.Streets(index))
        {
            Vector3 side = Vector3.Cross(Vector3.up, dir);
            float step = plant ? 20f : 14.5f;
            for (float s = plant ? 15f : 11f; s < 62f; s += step)
            {
                for (int k = -1; k <= 1; k += 2)
                {
                    float w = plant ? Rnd(12f, 16f) : Rnd(7.6f, 11f), d = plant ? Rnd(9f, 12f) : Rnd(6.6f, 8.8f);
                    float h = plant ? Rnd(5f, 6.4f) : art.NextDouble() < 0.45 ? Rnd(5.7f, 6.3f) : Rnd(3.1f, 3.5f);
                    float tilt = Rnd(-3f, 3f);
                    if (limit <= 0 || art.NextDouble() > 0.9) continue;
                    Vector3 p = c + dir * (s + Rnd(-1f, 1f)) + side * k * (4.9f + d * 0.5f + Rnd(0.6f, 2.4f));
                    Quaternion q = Quaternion.LookRotation(side * k) * Quaternion.Euler(0f, tilt, 0f);
                    float r = Mathf.Sqrt(w * w + d * d) * 0.5f;
                    if (!FreeSpot(p, r * 0.94f) || OnRoad(p, q, w, d)) continue;
                    limit--;
                    var box = new Vector3(w, h, d);
                    Solid(transform, "Дом", p + Vector3.up * h * 0.5f, q, box);
                    WorldArt.House(transform, p, q, box, art, plant);
                    MapArt.Add(plant ? MapArt.Kind.Plant : MapArt.Kind.House, p, q.eulerAngles.y, w + 0.8f, d + 0.8f);
                    LootPoints.Add(p + q * new Vector3(Rnd(1.2f, w * 0.45f) * (art.Next(2) * 2 - 1), 0f, -d * 0.5f - 1.1f));
                    LootPoints.Add(p + q * new Vector3((w * 0.5f + 1.1f) * (art.Next(2) * 2 - 1), 0f, Rnd(-0.4f, 0.4f) * d));
                    LootPoints.Add(p + q * new Vector3(Rnd(-0.4f, 0.4f) * w, 0f, d * 0.5f + 1.2f));
                    Take(p, r * 0.94f);

                    if (plant)
                    {
                        PlaceBarrels(p + q * new Vector3(w * 0.5f - 0.6f, 0f, -d * 0.5f - 0.7f), art.Next(1, 4));
                        continue;
                    }
                    // Палисадник: забор вдоль улицы до соседнего дома
                    float len = step - w - 1.1f;
                    Vector3 f = c + dir * (s + step * 0.5f) + side * k * 5.6f;
                    if (len > 2.2f && art.NextDouble() < 0.8 && Roads.At(f.x, f.z) < 0.15f)
                    {
                        Quaternion fq = Quaternion.LookRotation(side * k);
                        Solid(transform, "Забор", f + Vector3.up * 0.66f, fq, new Vector3(len, 1.32f, 0.16f));
                        VillageArt.Fence(transform, f, fq, len, art);
                    }
                }
            }
            // Блокпост: мешки с двух сторон дороги, проезд посередине
            for (int k = -1; k <= 1; k += 2)
            {
                Vector3 p = c + dir * (63f + k * 1.6f) + side * k * 2.5f;
                if (!FreeSpot(p, 1.2f)) continue;
                PlaceBags(p, 90f - Quaternion.LookRotation(dir).eulerAngles.y);
                Take(p, 1.4f);
            }
        }
    }

    private void PlaceBarrels(Vector3 at, int count)
    {
        for (int i = 0; i < count; i++)
        {
            Vector3 p = at + new Vector3(Rnd(-0.1f, 0.1f) + i * 0.63f, 0f, Rnd(-0.12f, 0.12f));
            if (!FreeSpot(p, 0.1f)) continue;
            Solid(transform, "Бочка", p + Vector3.up * 0.44f, Quaternion.identity, new Vector3(0.54f, 0.88f, 0.54f));
            VillageArt.Barrel(transform, p, Rnd(0f, 360f), art.Next(3));
        }
    }

    private static bool OnRoad(Vector3 p, Quaternion q, float w, float d)
    {
        for (int x = -2; x <= 2; x++)
        {
            for (int z = -2; z <= 2; z++)
            {
                Vector3 c = p + q * new Vector3(x * (w * 0.25f + 0.2f), 0f, z * (d * 0.25f + 0.2f));
                if (Roads.At(c.x, c.z) > 0.12f) return true;
            }
        }
        return false;
    }

    /// Столбы с проводами вдоль дорог
    private void AddPoles()
    {
        foreach (List<Vector3> line in Roads.Lines)
        {
            var tops = new List<Vector3>();
            for (int i = 4; i + 1 < line.Count; i += 11)
            {
                Vector3 dir = (line[i + 1] - line[i]).normalized, side = Vector3.Cross(Vector3.up, dir);
                Vector3 p = line[i] + side * 4.75f;
                if (!FreeSpot(p, 0.35f)) p = line[i] - side * 4.75f;
                if (FreeSpot(p, 0.35f) && Roads.At(p.x, p.z) < 0.3f) tops.Add(p);
            }
            for (int i = 0; i < tops.Count; i++)
            {
                Vector3 d = i + 1 < tops.Count ? tops[i + 1] - tops[i] : tops[i] - tops[Mathf.Max(0, i - 1)];
                if (d.sqrMagnitude < 1f) d = Vector3.forward;
                Quaternion q = Quaternion.LookRotation(d);
                bool wire = i + 1 < tops.Count && d.magnitude < 48f;
                var go = new GameObject("Столб");
                go.transform.SetParent(transform, false);
                go.transform.localPosition = tops[i] + Vector3.up * 3.9f;
                CapsuleCollider col = go.AddComponent<CapsuleCollider>();
                col.radius = 0.16f;
                col.height = 7.8f;
                VillageArt.Pole(transform, tops[i], q, wire ? Quaternion.Inverse(q) * d : (Vector3?)null);
                Take(tops[i], 0.6f);
            }
        }
    }

    private void PlaceTrees(Transform poi, int count)
    {
        for (int t = 0; t < count; t++)
        {
            Vector2 o = Random.insideUnitCircle * 60f;
            Vector3 w = poi.localPosition + new Vector3(o.x, 0f, o.y);
            if (Free(w, 1.4f)) PlantTree(poi, new Vector3(o.x, 0f, o.y));
        }
    }

    private void PlantTree(Transform parent, Vector3 p)
    {
        var go = new GameObject("Дерево");
        go.transform.SetParent(parent, false);
        go.transform.localPosition = p + Vector3.up * 1.6f;
        CapsuleCollider c = go.AddComponent<CapsuleCollider>();
        c.radius = 0.27f;
        c.height = 3.4f;
        WorldArt.Tree(parent, p, art);
        MapArt.Add(MapArt.Kind.Tree, parent.localPosition + p, 0f, 5f, 5f);
        Take(parent.localPosition + p, 1.2f);
    }

    private void ScatterObstacles()
    {
        for (int i = 0; i < obstacleCount; i++)
        {
            Vector3 p = RandomPoint(Radius * 0.9f);
            float w = Random.Range(1f, 2.5f);
            float h = Random.Range(1f, 2f);
            var box = new Vector3(w, h, w * Random.Range(0.8f, 1.5f));
            if (!Free(p, box.magnitude * 0.6f)) continue;
            // В поле укрываются за валунами и старыми позициями из мешков, а не за одинокими кубами
            if (i % 5 < 3)
            {
                Solid(transform, "Валун", new Vector3(p.x, h * 0.42f, p.z), Quaternion.identity, new Vector3(box.x, h * 0.86f, box.z));
                WorldArt.Boulder(transform, p, Quaternion.identity, new Vector3(box.x * 1.2f, h, box.z * 1.2f), art.Next(3));
            }
            else
            {
                box.y = 1.12f;
                box.x = Mathf.Max(box.x, 1.9f);
                box.z = 0.85f;
                Quaternion q = Quaternion.Euler(0f, Rnd(0f, 360f), 0f);
                Solid(transform, "Укрытие", new Vector3(p.x, 0.56f, p.z), q, box);
                WorldArt.Cover(transform, p, box, art, 0).transform.localRotation = q;
            }
            Take(p, box.magnitude * 0.6f);
        }
    }

    // ---- Укрытия и природа ----

    private float Rnd(float a, float b) => a + (float)art.NextDouble() * (b - a);

    private void Take(Vector3 p, float r) => taken.Add(new Vector4(p.x, p.z, r, 0f));

    /// Место свободно и не на дороге
    private bool Free(Vector3 p, float r) => Roads.At(p.x, p.z) < 0.12f && FreeSpot(p, r);

    private bool FreeSpot(Vector3 p, float r)
    {
        foreach (Vector4 t in taken)
        {
            float dx = t.x - p.x, dz = t.y - p.z, d = t.z + r;
            if (dx * dx + dz * dz < d * d) return false;
        }
        return true;
    }

    /// Вокруг домов: стены, мешки с песком, контейнеры, ящики — есть где прятаться в бою
    private void AddCover()
    {
        for (int i = 0; i < PoiCenters.Count; i++)
        {
            Vector3 c = PoiCenters[i];
            bool industrial = Industrial(i);
            if (PoiNames[i] != "Лес")
            {
                for (int k = 0; k < (industrial ? 10 : 1); k++) TryPlace(c, 10f, 52f, 3.6f, PlaceContainer);
                for (int k = 0; k < (industrial ? 8 : 3); k++) TryPlace(c, 18f, 56f, 3.2f, PlaceWall);
            }
            for (int k = 0; k < 8; k++) TryPlace(c, 7f, 50f, 1.6f, PlaceBags);
            for (int k = 0; k < 10; k++) TryPlace(c, 7f, 48f, 1.3f, PlaceCrate);
            // Сады и дворы: деревья и кусты между домами
            if (industrial) continue;
            for (int k = 0; k < 16; k++) TryPlace(c, 14f, 66f, 2.4f, (p, _) => PlantTree(transform, p));
            for (int k = 0; k < 14; k++) TryPlace(c, 8f, 60f, 1f, (p, a) => WorldArt.Bush(transform, p, a, Rnd(0.8f, 1.3f)));
        }
    }

    private void TryPlace(Vector3 center, float from, float to, float radius, System.Action<Vector3, float> place)
    {
        for (int attempt = 0; attempt < 12; attempt++)
        {
            float a = Rnd(0f, Mathf.PI * 2f), r = Rnd(from, to);
            Vector3 p = center + new Vector3(Mathf.Cos(a) * r, 0f, Mathf.Sin(a) * r);
            if (!Free(p, radius)) continue;
            place(p, a * Mathf.Rad2Deg);
            Take(p, radius);
            return;
        }
    }

    private void PlaceContainer(Vector3 p, float angle)
    {
        Quaternion q = Quaternion.Euler(0f, Mathf.Round(angle / 90f) * 90f + Rnd(-7f, 7f), 0f);
        Solid(transform, "Контейнер", p + Vector3.up * 1.3f, q, new Vector3(6f, 2.6f, 2.4f));
        WorldArt.Container(transform, p, q, art.Next(4));
        MapArt.Add(MapArt.Kind.Container, p, q.eulerAngles.y, 6f, 2.4f);
        LootPoints.Add(p + q * new Vector3(Rnd(-2f, 2f), 0f, 2f * (art.Next(2) * 2 - 1)));
        if (art.NextDouble() > 0.3) return;
        Quaternion q2 = q * Quaternion.Euler(0f, Rnd(-9f, 9f), 0f);
        Solid(transform, "Контейнер", p + Vector3.up * 3.9f, q2, new Vector3(6f, 2.6f, 2.4f));
        WorldArt.Container(transform, p + Vector3.up * 2.6f, q2, art.Next(4));
    }

    private void PlaceWall(Vector3 p, float angle)
    {
        Quaternion q = Quaternion.Euler(0f, 90f - angle, 0f);
        float len = Rnd(4f, 6.2f), h = art.NextDouble() < 0.5 ? 1.15f : 2.1f;
        Solid(transform, "Стена", p + Vector3.up * h * 0.5f, q, new Vector3(len, h, 0.42f));
        WorldArt.Wall(transform, p, q, len, h);
    }

    private void PlaceBags(Vector3 p, float angle)
    {
        Quaternion q = Quaternion.Euler(0f, 90f - angle + Rnd(-25f, 25f), 0f);
        var s = new Vector3(Rnd(2f, 2.7f), 1.12f, 0.8f);
        Solid(transform, "Мешки", p + Vector3.up * s.y * 0.5f, q, s);
        WorldArt.Prop("sandbags", ArtLib.Lit("canvas", "canvas_d", "canvas_n", new Color(0.92f, 0.88f, 0.76f), 0.08f), transform, p, q, s);
    }

    private void PlaceCrate(Vector3 p, float angle)
    {
        float s = Rnd(0.95f, 1.35f);
        var box = new Vector3(s, s, s);
        Quaternion q = Quaternion.Euler(0f, angle, 0f);
        Solid(transform, "Ящик", p + Vector3.up * s * 0.5f, q, box);
        GameObject g = WorldArt.Cover(transform, p, box, art, 1);
        g.transform.localRotation = q;
    }

    /// Перелески, одиночные деревья, валуны и кусты по всему острову
    private void AddNature()
    {
        float r = Radius * 0.93f;
        for (int grove = 0; grove < 30; grove++)
        {
            var c = new Vector3(Rnd(-r, r), 0f, Rnd(-r, r));
            int n = art.Next(7, 14);
            for (int i = 0; i < n; i++)
            {
                Vector3 p = c + new Vector3(Rnd(-17f, 17f), 0f, Rnd(-17f, 17f));
                if (Mathf.Max(Mathf.Abs(p.x), Mathf.Abs(p.z)) < r && Free(p, 2.2f)) PlantTree(transform, p);
            }
        }
        for (int i = 0; i < 90; i++)
        {
            var p = new Vector3(Rnd(-r, r), 0f, Rnd(-r, r));
            float s = Rnd(1.2f, 3.4f);
            if (!Free(p, s * 0.7f)) continue;
            var scale = new Vector3(s, s * Rnd(0.55f, 0.9f), s * Rnd(0.8f, 1.2f));
            Quaternion q = Quaternion.Euler(0f, Rnd(0f, 360f), 0f);
            Solid(transform, "Камень", p + Vector3.up * scale.y * 0.42f, q, new Vector3(scale.x * 0.80f, scale.y * 0.86f, scale.z * 0.80f));
            WorldArt.Boulder(transform, p, q, scale, art.Next(3));
            MapArt.Add(MapArt.Kind.Rock, p, 0f, s, s);
            Take(p, s * 0.7f);
        }
        for (int i = 0; i < 260; i++)
        {
            var p = new Vector3(Rnd(-r, r), 0f, Rnd(-r, r));
            if (Free(p, 0.8f)) WorldArt.Bush(transform, p, Rnd(0f, 360f), Rnd(0.8f, 1.5f));
        }
    }

    /// Невидимые стены по краю: дальше начинаются горы
    private void AddBorders()
    {
        var root = new GameObject("Границы").transform;
        for (int i = 0; i < 4; i++)
        {
            Quaternion q = Quaternion.Euler(0f, i * 90f, 0f);
            GameObject wall = Solid(root, "Граница", transform.position + q * new Vector3(0f, 20f, size * 0.5f + 0.5f), q, new Vector3(size + 2f, 60f, 1f));
            wall.layer = 2;      // Ignore Raycast: пули пролетают
        }
    }

    /// Невидимая коробка столкновений
    private static GameObject Solid(Transform parent, string title, Vector3 localPos, Quaternion rot, Vector3 box)
    {
        var go = new GameObject(title);
        go.transform.SetParent(parent, false);
        go.transform.localPosition = localPos;
        go.transform.localRotation = rot;
        go.AddComponent<BoxCollider>().size = box;
        return go;
    }

    /// Случайная точка на суше для лута (высоту и проходимость проверяет NavMesh при спавне)
    public Vector3 RandomLandPoint() => RandomPoint(Radius * 0.9f);

    private Vector3 RandomPoint(float maxRadius)
    {
        Vector2 p = Random.insideUnitCircle * maxRadius;
        return new Vector3(p.x, 0f, p.y);
    }

    private void BakeNavMesh()
    {
        NavMeshSurface surface = gameObject.AddComponent<NavMeshSurface>();
        surface.collectObjects = CollectObjects.Children;
        surface.useGeometry = NavMeshCollectGeometry.PhysicsColliders;
        surface.overrideVoxelSize = true;
        surface.voxelSize = voxelSize;
        surface.BuildNavMesh();
    }

    private void CollectSpawns()
    {
        SpawnPoints.Clear();
        for (int attempt = 0; attempt < 3000 && SpawnPoints.Count < spawnCount; attempt++)
        {
            Vector3 p = RandomPoint(Radius * 0.85f);
            if (!NavMesh.SamplePosition(p, out NavMeshHit hit, 2f, NavMesh.AllAreas) || hit.position.y > 0.4f) continue;     // не на ящике

            bool farEnough = true;
            foreach (Vector3 s in SpawnPoints)
            {
                if (Vector3.Distance(s, hit.position) < 12f) { farEnough = false; break; }
            }
            if (farEnough) SpawnPoints.Add(hit.position + Vector3.up * 0.1f);
        }
    }
}
