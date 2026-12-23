using System.Collections.Generic;
using UnityEngine;
using UnityEngine.Rendering;

/// Мелочи, без которых посёлок выглядит макетом: заборы, столбы с проводами, бочки, лес по краю острова.
public static class VillageArt
{
    private static Material Wood => ArtLib.Lit("fence", "planks_d", "planks_n", new Color(0.72f, 0.67f, 0.60f), 0.10f);
    private static Material Post => ArtLib.Lit("post", "bark_d", "bark_n", new Color(0.62f, 0.55f, 0.48f), 0.08f);
    private static Material Wire => ArtLib.Lit("wire", "metal_d", "metal_n", new Color(0.10f, 0.10f, 0.11f), 0.3f);
    private static Material Paint(int i) => ArtLib.Lit("barrel" + i, "metal_d", "metal_n",
        new[] { new Color(0.24f, 0.36f, 0.50f), new Color(0.60f, 0.24f, 0.17f), new Color(0.34f, 0.38f, 0.26f) }[i % 3], 0.45f, 0.2f);

    /// Дощатый забор длиной len вдоль оси X
    public static void Fence(Transform parent, Vector3 pos, Quaternion rot, float len, System.Random rnd)
    {
        var k = new MeshKit();
        int posts = Mathf.Max(2, Mathf.RoundToInt(len / 2f) + 1);
        for (int i = 0; i < posts; i++)
            k.Box(Post, new Vector3(-len * 0.5f + len * i / (posts - 1), 0.68f, 0.06f), new Vector3(0.11f, 1.36f, 0.11f), 1.2f, 0.9f);
        foreach (float y in new[] { 0.36f, 1.02f }) k.Box(Wood, new Vector3(0f, y, 0.02f), new Vector3(len, 0.09f, 0.045f), 1.4f, 0.8f, true);
        for (float x = -len * 0.5f + 0.09f; x < len * 0.5f - 0.05f; x += 0.165f)
        {
            if (rnd.NextDouble() < 0.05) continue;      // выпавшая доска
            float h = 1.22f + (float)rnd.NextDouble() * 0.10f;
            k.Box(Wood, new Vector3(x, h * 0.5f + 0.05f, -0.02f), new Vector3(0.13f, h, 0.022f), 1.1f, 0.78f + (float)rnd.NextDouble() * 0.30f);
        }
        k.Build("Забор: вид", parent, pos, rot);
    }

    /// Столб линии электропередачи. to — вершина следующего столба в координатах этого, null — провода кончились
    public static void Pole(Transform parent, Vector3 pos, Quaternion rot, Vector3? to)
    {
        var k = new MeshKit();
        k.Tube(Post, new Vector3(0f, -0.2f, 0f), new Vector3(0f, 7.9f, 0f), 0.15f, 0.105f, 8, 1.1f, 1f);
        k.Box(Wood, new Vector3(0f, 7.35f, 0f), new Vector3(1.7f, 0.11f, 0.10f), 1.2f, 0.7f, true);
        foreach (float x in new[] { -0.72f, 0.72f })
        {
            k.Tube(Wire, new Vector3(x, 7.40f, 0f), new Vector3(x, 7.58f, 0f), 0.045f, 0.03f, 6, 1f, 2f);
            if (to == null) continue;
            Vector3 a = new Vector3(x, 7.57f, 0f), b = to.Value + new Vector3(x, 7.57f, 0f);
            const int n = 8;
            for (int i = 0; i < n; i++)
            {
                float t0 = i / (float)n, t1 = (i + 1) / (float)n;
                k.Tube(Wire, Sag(a, b, t0), Sag(a, b, t1), 0.014f, 0.014f, 3, 1f, 1f);
            }
        }
        GameObject go = k.Build("Столб: вид", parent, pos, rot);
        go.GetComponent<Renderer>().shadowCastingMode = ShadowCastingMode.On;
    }

    private static Vector3 Sag(Vector3 a, Vector3 b, float t) => Vector3.Lerp(a, b, t) + Vector3.down * 3.2f * t * (1f - t);

    /// Стальная бочка с рёбрами
    public static void Barrel(Transform parent, Vector3 pos, float yaw, int tint)
    {
        var k = new MeshKit();
        Material m = Paint(tint);
        k.Tube(m, new Vector3(0f, 0f, 0f), new Vector3(0f, 0.88f, 0f), 0.285f, 0.285f, 18, 1.2f, 0.95f);
        foreach (float y in new[] { 0.01f, 0.28f, 0.58f, 0.85f })
            k.Tube(m, new Vector3(0f, y, 0f), new Vector3(0f, y + 0.035f, 0f), 0.300f, 0.300f, 18, 1.2f, 1.05f, true);
        k.Disc(m, new Vector3(0f, 0.865f, 0f), 0.285f, 18, 1.2f, 0.8f);
        k.Build("Бочка: вид", parent, pos, Quaternion.Euler(0f, yaw, 0f));
    }

    /// Лес на склонах за границей острова: далёкие модели, склеенные по участкам
    public static void ForestRing(Transform parent, float half, int seed)
    {
        ArtLib.Load();
        var rnd = new System.Random(seed);
        const int chunks = 28, perChunk = 17;
        for (int c = 0; c < chunks; c++)
        {
            foreach (bool pine in new[] { true, false })
            {
                var wood = new List<CombineInstance>();
                var leaf = new List<CombineInstance>();
                for (int i = 0; i < perChunk; i++)
                {
                    bool isPine = rnd.NextDouble() < 0.72;
                    float along = ((c % 7) + (float)rnd.NextDouble()) / 7f * 2f - 1f;
                    float away = half + 9f + Mathf.Pow((float)rnd.NextDouble(), 1.6f) * 95f;
                    Quaternion side = Quaternion.Euler(0f, c / 7 * 90f, 0f);
                    Vector3 p = side * new Vector3(along * (half + 40f), 0f, away);
                    float s = 0.9f + (float)rnd.NextDouble() * 0.7f, yaw = (float)rnd.NextDouble() * 360f;
                    int kind = rnd.Next(2);
                    if (isPine != pine) continue;
                    p.y = WorldArt.Relief(p.x, p.z, half, 11) - 0.5f;
                    Matrix4x4 m = Matrix4x4.TRS(p, Quaternion.Euler(0f, yaw, 0f), Vector3.one * s);
                    string id = (pine ? "pine" : "tree") + kind;
                    wood.Add(new CombineInstance { mesh = ArtLib.Meshes[id + "_w1"], transform = m });
                    leaf.Add(new CombineInstance { mesh = ArtLib.Meshes[id + "_f1"], transform = m });
                }
                if (wood.Count == 0) continue;
                Chunk(parent, wood, Post);
                Chunk(parent, leaf, ArtLib.Foliage(pine ? "pine_d" : "leaf_d", pine ? 0.07f : 0.11f));
            }
        }
    }

    private static void Chunk(Transform parent, List<CombineInstance> parts, Material mat)
    {
        var mesh = new Mesh { name = "Лес" };
        mesh.CombineMeshes(parts.ToArray(), true, true);
        var go = new GameObject("Лес: край");
        go.transform.SetParent(parent, false);
        go.AddComponent<MeshFilter>().sharedMesh = mesh;
        MeshRenderer r = go.AddComponent<MeshRenderer>();
        r.sharedMaterial = mat;
        r.shadowCastingMode = ShadowCastingMode.Off;
    }
}
