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

    private System.Random art;                                       // своя случайность: картинка не сбивает карту
    private readonly List<Vector4> taken = new List<Vector4>();      // занятые круги: x, z, радиус

    private static readonly string[] PoiNames = { "Посёлок", "Порт", "Завод", "Лес", "Ферма", "Маяк", "Карьер" };

    public void Build()
    {
        Random.InitState(seed);
        art = new System.Random(seed);
        ArtLib.Load();
        PoiCenters.Clear();
        taken.Clear();
        WorldArt.Built.Clear();
        CreateGround();
        CreatePois();
        ScatterObstacles();
        AddCover();
        AddNature();
        BakeNavMesh();
        CollectSpawns();
        WorldArt.Ground(transform, size, PoiCenters, 11);
        AddBorders();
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

            var poi = new GameObject(PoiNames[i]).transform;
            poi.SetParent(transform, false);
            poi.localPosition = c;

            if (PoiNames[i] == "Лес") PlaceTrees(poi, 30);
            else PlaceHouses(poi, Random.Range(3, 7));
        }
    }

    private void PlaceHouses(Transform poi, int count)
    {
        for (int h = 0; h < count; h++)
        {
            Vector2 o = Random.insideUnitCircle * 25f;
            float w = Random.Range(4f, 8f);
            float height = Random.Range(3f, 7f);
            float d = Random.Range(4f, 8f);
            Solid(poi, "Дом", new Vector3(o.x, height * 0.5f, o.y), Quaternion.identity, new Vector3(w, height, d));
            WorldArt.House(poi, new Vector3(o.x, 0f, o.y), new Vector3(w, height, d), art);
            Take(poi.localPosition + new Vector3(o.x, 0f, o.y), Mathf.Max(w, d) * 0.72f);
        }
    }

    private void PlaceTrees(Transform poi, int count)
    {
        for (int t = 0; t < count; t++)
        {
            Vector2 o = Random.insideUnitCircle * 60f;
            PlantTree(poi, new Vector3(o.x, 0f, o.y));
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
            Solid(transform, "Укрытие", new Vector3(p.x, h * 0.5f, p.z), Quaternion.identity, box);
            WorldArt.Cover(transform, p, box, art);
            Take(p, box.magnitude * 0.6f);
        }
    }

    // ---- Укрытия и природа ----

    private float Rnd(float a, float b) => a + (float)art.NextDouble() * (b - a);

    private void Take(Vector3 p, float r) => taken.Add(new Vector4(p.x, p.z, r, 0f));

    private bool Free(Vector3 p, float r)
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
            bool industrial = PoiNames[i] == "Порт" || PoiNames[i] == "Завод" || PoiNames[i] == "Карьер";
            if (PoiNames[i] != "Лес")
            {
                for (int k = 0; k < (industrial ? 9 : 2); k++) TryPlace(c, 8f, 40f, 3.6f, PlaceContainer);
                for (int k = 0; k < 7; k++) TryPlace(c, 18f, 42f, 3.2f, PlaceWall);
            }
            for (int k = 0; k < 9; k++) TryPlace(c, 5f, 38f, 1.6f, PlaceBags);
            for (int k = 0; k < 8; k++) TryPlace(c, 5f, 38f, 1.3f, PlaceCrate);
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
        GameObject g = WorldArt.Cover(transform, p, box, art);
        g.transform.localRotation = q;
    }

    /// Перелески, одиночные деревья, валуны и кусты по всему острову
    private void AddNature()
    {
        float r = Radius * 0.93f;
        for (int grove = 0; grove < 26; grove++)
        {
            var c = new Vector3(Rnd(-r, r), 0f, Rnd(-r, r));
            int n = art.Next(5, 12);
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
            if (!NavMesh.SamplePosition(p, out NavMeshHit hit, 2f, NavMesh.AllAreas)) continue;

            bool farEnough = true;
            foreach (Vector3 s in SpawnPoints)
            {
                if (Vector3.Distance(s, hit.position) < 12f) { farEnough = false; break; }
            }
            if (farEnough) SpawnPoints.Add(hit.position + Vector3.up * 0.1f);
        }
    }
}
