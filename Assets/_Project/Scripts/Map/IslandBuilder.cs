using System.Collections.Generic;
using Unity.AI.Navigation;
using UnityEngine;
using UnityEngine.AI;

/// Строит остров прототипа кодом: земля 1×1 км, 7 точек интереса, препятствия, точки спавна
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

    private static readonly string[] PoiNames = { "Посёлок", "Порт", "Завод", "Лес", "Ферма", "Маяк", "Карьер" };

    public void Build()
    {
        Random.InitState(seed);
        PoiCenters.Clear();
        CreateGround();
        CreatePois();
        ScatterObstacles();
        BakeNavMesh();
        CollectSpawns();
    }

    private void CreateGround()
    {
        GameObject ground = GameObject.CreatePrimitive(PrimitiveType.Cube);
        ground.name = "Земля";
        ground.transform.SetParent(transform, false);
        ground.transform.localPosition = new Vector3(0f, -0.5f, 0f);
        ground.transform.localScale = new Vector3(size, 1f, size);
        CharacterFactory.Paint(ground, new Color(0.35f, 0.55f, 0.3f));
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
            Prim(poi, PrimitiveType.Cube, new Vector3(o.x, height * 0.5f, o.y), new Vector3(w, height, d), new Color(0.7f, 0.65f, 0.55f));
        }
    }

    private void PlaceTrees(Transform poi, int count)
    {
        for (int t = 0; t < count; t++)
        {
            Vector2 o = Random.insideUnitCircle * 60f;
            Prim(poi, PrimitiveType.Cylinder, new Vector3(o.x, 1.5f, o.y), new Vector3(0.5f, 1.5f, 0.5f), new Color(0.4f, 0.25f, 0.15f));
            Prim(poi, PrimitiveType.Sphere, new Vector3(o.x, 3.6f, o.y), new Vector3(2.4f, 2.4f, 2.4f), new Color(0.15f, 0.45f, 0.2f));
        }
    }

    private void ScatterObstacles()
    {
        for (int i = 0; i < obstacleCount; i++)
        {
            Vector3 p = RandomPoint(Radius * 0.9f);
            float w = Random.Range(1f, 2.5f);
            float h = Random.Range(1f, 2f);
            Prim(transform, PrimitiveType.Cube, new Vector3(p.x, h * 0.5f, p.z),
                new Vector3(w, h, w * Random.Range(0.8f, 1.5f)), new Color(0.5f, 0.4f, 0.3f));
        }
    }

    private void Prim(Transform parent, PrimitiveType type, Vector3 localPos, Vector3 scale, Color color)
    {
        GameObject go = GameObject.CreatePrimitive(type);
        go.transform.SetParent(parent, false);
        go.transform.localPosition = localPos;
        go.transform.localScale = scale;
        CharacterFactory.Paint(go, color);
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
