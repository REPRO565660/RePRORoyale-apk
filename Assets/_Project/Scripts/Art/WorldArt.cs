using System.Collections.Generic;
using UnityEngine;
using UnityEngine.Rendering;

/// Собирает сетку из граней с текстурой в метрах. Несколько материалов в одной модели.
public class MeshKit
{
    private readonly List<Vector3> v = new List<Vector3>();
    private readonly List<Vector3> n = new List<Vector3>();
    private readonly List<Vector4> t = new List<Vector4>();
    private readonly List<Vector2> uv = new List<Vector2>();
    private readonly List<Color32> c = new List<Color32>();
    private readonly List<Material> mats = new List<Material>();
    private readonly List<List<int>> tris = new List<List<int>>();

    /// Прямоугольник: угол, вправо, вверх (в метрах). uv — размер текстуры в метрах; 0 — на весь прямоугольник.
    public void Quad(Material m, Vector3 o, Vector3 right, Vector3 up, float tile, float shade = 1f, float shadeTop = -1f, Vector2 shift = default)
    {
        Vector3 nr = Vector3.Cross(up, right).normalized;
        int b = v.Count;
        float w = right.magnitude, h = up.magnitude;
        v.Add(o); v.Add(o + right); v.Add(o + up); v.Add(o + right + up);
        Vector2 s = tile > 0f ? new Vector2(w / tile, h / tile) : Vector2.one;
        uv.Add(shift); uv.Add(shift + new Vector2(s.x, 0f)); uv.Add(shift + new Vector2(0f, s.y)); uv.Add(shift + s);
        Vector3 tr = right.normalized;
        float sign = Vector3.Dot(Vector3.Cross(nr, tr), up) >= 0f ? 1f : -1f;
        if (shadeTop < 0f) shadeTop = shade;
        for (int i = 0; i < 4; i++)
        {
            n.Add(nr);
            t.Add(new Vector4(tr.x, tr.y, tr.z, sign));
            byte q = (byte)Mathf.Clamp((i < 2 ? shade : shadeTop) * 200f, 0f, 255f);
            c.Add(new Color32(q, q, q, 0));
        }
        List<int> l = Tris(m);
        l.Add(b); l.Add(b + 2); l.Add(b + 1);
        l.Add(b + 1); l.Add(b + 2); l.Add(b + 3);
    }

    /// Брусок по центру и размерам
    public void Box(Material m, Vector3 p, Vector3 s, float tile, float shade = 1f, bool bottom = false)
    {
        Vector3 h = s * 0.5f;
        Vector3 x = Vector3.right * s.x, y = Vector3.up * s.y, z = Vector3.forward * s.z;
        Quad(m, p + new Vector3(-h.x, -h.y, -h.z), x, y, tile, shade);
        Quad(m, p + new Vector3(h.x, -h.y, h.z), -x, y, tile, shade);
        Quad(m, p + new Vector3(-h.x, -h.y, h.z), -z, y, tile, shade);
        Quad(m, p + new Vector3(h.x, -h.y, -h.z), z, y, tile, shade);
        Quad(m, p + new Vector3(-h.x, h.y, -h.z), x, z, tile, shade * 1.05f);
        if (bottom) Quad(m, p + new Vector3(-h.x, -h.y, h.z), x, -z, tile, shade * 0.6f);
    }

    /// Труба или конус от a до b с гладкими боками
    public void Tube(Material m, Vector3 a, Vector3 b, float ra, float rb, int sides, float tile, float shade, bool caps = false)
    {
        Vector3 d = (b - a).normalized;
        Vector3 x = Vector3.Cross(d, Mathf.Abs(d.y) > 0.9f ? Vector3.right : Vector3.up).normalized, z = Vector3.Cross(x, d);
        float len = Vector3.Distance(a, b), round = 2f * Mathf.PI * Mathf.Max(ra, rb);
        int b0 = v.Count;
        byte q = (byte)Mathf.Clamp(shade * 200f, 0f, 255f);
        for (int i = 0; i <= sides; i++)
        {
            float f = i / (float)sides, ang = f * Mathf.PI * 2f;
            Vector3 o = x * Mathf.Cos(ang) + z * Mathf.Sin(ang), tn = -x * Mathf.Sin(ang) + z * Mathf.Cos(ang);
            for (int e = 0; e < 2; e++)
            {
                v.Add(e == 0 ? a + o * ra : b + o * rb);
                n.Add(o);
                t.Add(new Vector4(tn.x, tn.y, tn.z, 1f));
                uv.Add(new Vector2(f * round, e * len) / tile);
                c.Add(new Color32(q, q, q, 0));
            }
        }
        List<int> l = Tris(m);
        for (int i = 0; i < sides; i++)
        {
            int k = b0 + i * 2;
            Vector3 face = Vector3.Cross(v[k + 1] - v[k], v[k + 2] - v[k]);
            bool ok = Vector3.Dot(face, n[k]) > 0f;
            l.Add(k); l.Add(ok ? k + 1 : k + 2); l.Add(ok ? k + 2 : k + 1);
            l.Add(k + 2); l.Add(ok ? k + 1 : k + 3); l.Add(ok ? k + 3 : k + 1);
        }
        if (!caps) return;
        Disc(m, b, rb, sides, tile, shade);
    }

    /// Круглая крышка, смотрит вверх
    public void Disc(Material m, Vector3 p, float r, int sides, float tile, float shade)
    {
        int b0 = v.Count;
        byte q = (byte)Mathf.Clamp(shade * 200f, 0f, 255f);
        for (int i = 0; i < sides; i++)
        {
            float ang = i / (float)sides * Mathf.PI * 2f;
            var o = new Vector3(Mathf.Cos(ang) * r, 0f, Mathf.Sin(ang) * r);
            v.Add(p + o);
            n.Add(Vector3.up);
            t.Add(new Vector4(1f, 0f, 0f, -1f));
            uv.Add(new Vector2(o.x, o.z) / tile);
            c.Add(new Color32(q, q, q, 0));
        }
        List<int> l = Tris(m);
        for (int i = 1; i + 1 < sides; i++) { l.Add(b0); l.Add(b0 + i + 1); l.Add(b0 + i); }
    }

    /// Треугольник фронтона
    public void Tri(Material m, Vector3 a, Vector3 b, Vector3 top, float tile, float shade)
    {
        Vector3 r = b - a;
        Vector3 nr = Vector3.Cross(top - a, r).normalized;
        int i0 = v.Count;
        Vector3 rn = r.normalized;
        foreach (Vector3 p in new[] { a, b, top })
        {
            v.Add(p);
            n.Add(nr);
            t.Add(new Vector4(rn.x, rn.y, rn.z, -1f));
            uv.Add(new Vector2(Vector3.Dot(p - a, rn), p.y) / tile);
            byte q = (byte)(shade * 200f);
            c.Add(new Color32(q, q, q, 0));
        }
        List<int> l = Tris(m);
        l.Add(i0); l.Add(i0 + 2); l.Add(i0 + 1);
    }

    private List<int> Tris(Material m)
    {
        int i = mats.IndexOf(m);
        if (i < 0)
        {
            i = mats.Count;
            mats.Add(m);
            tris.Add(new List<int>());
        }
        return tris[i];
    }

    public GameObject Build(string name, Transform parent, Vector3 localPos, Quaternion rot)
    {
        var mesh = new Mesh { name = name };
        if (v.Count > 65000) mesh.indexFormat = IndexFormat.UInt32;
        mesh.SetVertices(v);
        mesh.SetNormals(n);
        mesh.SetTangents(t);
        mesh.SetUVs(0, uv);
        mesh.SetColors(c);
        mesh.subMeshCount = mats.Count;
        for (int i = 0; i < mats.Count; i++) mesh.SetTriangles(tris[i], i);
        mesh.RecalculateBounds();
        var go = new GameObject(name);
        go.transform.SetParent(parent, false);
        go.transform.localPosition = localPos;
        go.transform.localRotation = rot;
        go.AddComponent<MeshFilter>().sharedMesh = mesh;
        go.AddComponent<MeshRenderer>().sharedMaterials = mats.ToArray();
        WorldArt.Built.Add(go);
        return go;
    }
}

/// Внешний вид острова: земля с холмами вокруг, дома, деревья, камни, укрытия, свет и небо.
/// Столкновения задаёт IslandBuilder, здесь только картинка.
public static class WorldArt
{
    /// Модели зданий и укрытий: их IslandBuilder склеивает в пачки для быстрой отрисовки
    public static readonly List<GameObject> Built = new List<GameObject>();

    private static readonly Vector3 SunDir = new Vector3(-0.52f, 0.46f, 0.72f);

    // ---- Материалы ----

    private static Material Plaster(int i) => ArtLib.Lit("plaster" + i, "plaster_d", "plaster_n",
        new[] { new Color(0.92f, 0.90f, 0.85f), new Color(0.84f, 0.77f, 0.64f), new Color(0.72f, 0.78f, 0.78f), new Color(0.82f, 0.71f, 0.64f) }[i % 4], 0.12f);
    private static Material Brick => ArtLib.Lit("brick", "brick_d", "brick_n", new Color(0.92f, 0.88f, 0.85f), 0.12f);
    private static Material Concrete => ArtLib.Lit("concrete", "concrete_d", "concrete_n", Color.white, 0.16f);
    private static Material Planks => ArtLib.Lit("planks", "planks_d", "planks_n", new Color(1f, 0.96f, 0.90f), 0.14f);
    private static Material Dark => ArtLib.Lit("planks_dark", "planks_d", "planks_n", new Color(0.50f, 0.44f, 0.40f), 0.14f);
    private static Material Frame => ArtLib.Lit("planks_frame", "planks_d", "planks_n", new Color(0.78f, 0.72f, 0.64f), 0.14f);
    private static Material Roof(int i) => ArtLib.Lit("roof" + i, "metal_d", "metal_n",
        new[] { new Color(0.52f, 0.30f, 0.24f), new Color(0.42f, 0.46f, 0.48f), new Color(0.36f, 0.44f, 0.36f) }[i % 3], 0.38f);
    private static Material Metal(int i) => ArtLib.Lit("metal" + i, "metal_d", "metal_n",
        new[] { new Color(0.30f, 0.42f, 0.52f), new Color(0.62f, 0.30f, 0.20f), new Color(0.40f, 0.46f, 0.32f), new Color(0.72f, 0.62f, 0.34f) }[i % 4], 0.42f, 0.15f);
    private static Material Window => ArtLib.Lit("window", "window_d", "window_n", Color.white, 0.95f, 0f, true);
    private static Material Door => ArtLib.Lit("door", "door_d", "door_n", Color.white, 0.25f);
    private static Material Bark => ArtLib.Lit("bark", "bark_d", "bark_n", new Color(0.95f, 0.90f, 0.85f), 0.08f);
    private static Material Rock => ArtLib.Lit("rock", "rock_d", "rock_n", new Color(0.95f, 0.93f, 0.88f), 0.16f);
    private static Material Canvas => ArtLib.Lit("canvas", "canvas_d", "canvas_n", new Color(0.92f, 0.88f, 0.76f), 0.08f);

    // ---- Свет и небо ----

    /// Золотой час: низкое тёплое солнце, дымка. Вызывается и при сборке сцены, чтобы Unity не вырезал туман.
    public static void ApplyLighting()
    {
        Light sun = null;
        foreach (Light l in Object.FindObjectsOfType<Light>())
            if (l.type == LightType.Directional) sun = l;
        if (sun == null)
        {
            sun = new GameObject("Солнце").AddComponent<Light>();
            sun.type = LightType.Directional;
        }
        Vector3 dir = SunDir.normalized;
        sun.transform.rotation = Quaternion.LookRotation(-dir);
        sun.color = new Color(1f, 0.86f, 0.66f);
        sun.intensity = 1.85f;
        sun.shadows = LightShadows.Soft;
        sun.shadowStrength = 0.80f;
        sun.shadowBias = 0.06f;
        sun.shadowNormalBias = 0.35f;

        var sky = new Material(Resources.Load<Shader>("Shaders/ReproSky")) { name = "Небо" };
        sky.SetVector("_SunDir", dir);
        if (Application.isPlaying) RenderSettings.skybox = sky;
        RenderSettings.sun = sun;
        RenderSettings.ambientMode = AmbientMode.Trilight;
        RenderSettings.ambientSkyColor = new Color(0.72f, 0.80f, 0.92f);
        RenderSettings.ambientEquatorColor = new Color(0.68f, 0.66f, 0.64f);
        RenderSettings.ambientGroundColor = new Color(0.46f, 0.42f, 0.35f);
        RenderSettings.reflectionIntensity = 0.55f;
        RenderSettings.fog = true;
        RenderSettings.fogMode = FogMode.ExponentialSquared;
        RenderSettings.fogDensity = 0.0020f;
        RenderSettings.fogColor = new Color(0.70f, 0.71f, 0.72f);
    }

    public static Material SkyMaterial()
    {
        var sky = new Material(Resources.Load<Shader>("Shaders/ReproSky")) { name = "Небо" };
        sky.SetVector("_SunDir", SunDir.normalized);
        return sky;
    }

    // ---- Земля ----

    /// Высота холмов и гор за границей острова; внутри острова ровно
    public static float Relief(float x, float z, float half, int seed)
    {
        float edge = Mathf.Max(Mathf.Abs(x), Mathf.Abs(z)) - half - 6f;
        if (edge <= 0f) return 0f;
        float k = Mathf.SmoothStep(0f, 1f, edge / 330f);
        float ridge = 1f - Mathf.Abs(Mathf.PerlinNoise(x * 0.0052f + seed, z * 0.0052f) * 2f - 1f);
        return k * (30f + 135f * ridge * ridge + 26f * Mathf.PerlinNoise(x * 0.021f, z * 0.021f + seed));
    }

    public static void Ground(Transform parent, float size, List<Vector3> pois, int seed)
    {
        const int cells = 150;
        float half = size * 0.5f, reach = size * 1.05f;
        var v = new Vector3[(cells + 1) * (cells + 1)];
        var c = new Color32[v.Length];
        for (int z = 0; z <= cells; z++)
        {
            for (int x = 0; x <= cells; x++)
            {
                float px = Mathf.Lerp(-reach, reach, x / (float)cells), pz = Mathf.Lerp(-reach, reach, z / (float)cells);
                float h = Relief(px, pz, half, seed), rock = Mathf.Clamp01((h - 45f) / 60f) * 0.9f;
                float dirt = 0f;
                foreach (Vector3 p in pois)
                    dirt = Mathf.Max(dirt, 1f - Mathf.InverseLerp(14f, 46f, Vector2.Distance(new Vector2(px, pz), new Vector2(p.x, p.z))));
                dirt = Mathf.Max(dirt * 0.62f, Mathf.PerlinNoise(px * 0.013f + 7f, pz * 0.013f + 3f) * 0.42f);
                int i = z * (cells + 1) + x;
                v[i] = new Vector3(px, h, pz);
                c[i] = new Color(dirt, rock, 0f, 0f);
            }
        }
        var tri = new int[cells * cells * 6];
        for (int z = 0, k = 0; z < cells; z++)
        {
            for (int x = 0; x < cells; x++)
            {
                int a = z * (cells + 1) + x, b = a + 1, d = a + cells + 1;
                tri[k++] = a; tri[k++] = d; tri[k++] = b;
                tri[k++] = b; tri[k++] = d; tri[k++] = d + 1;
            }
        }
        var m = new Mesh { name = "Земля", vertices = v, colors32 = c, triangles = tri };
        m.RecalculateNormals();
        var tan = new Vector4[v.Length];
        for (int i = 0; i < tan.Length; i++) tan[i] = new Vector4(1f, 0f, 0f, -1f);
        m.tangents = tan;
        m.RecalculateBounds();

        var mat = new Material(Resources.Load<Shader>("Shaders/ReproGround")) { name = "Земля" };
        mat.SetTexture("_Grass", ArtLib.Tex("grass_d"));
        mat.SetTexture("_GrassN", ArtLib.Tex("grass_n"));
        mat.SetTexture("_Dirt", ArtLib.Tex("dirt_d"));
        mat.SetTexture("_DirtN", ArtLib.Tex("dirt_n"));
        mat.SetTexture("_Rock", ArtLib.Tex("rock_d"));
        if (Roads.Map != null) mat.SetTexture("_Road", Roads.Map);
        mat.SetFloat("_Size", size);
        var go = new GameObject("Земля: вид");
        go.transform.SetParent(parent, false);
        go.AddComponent<MeshFilter>().sharedMesh = m;
        MeshRenderer r = go.AddComponent<MeshRenderer>();
        r.sharedMaterial = mat;
        r.shadowCastingMode = ShadowCastingMode.Off;
    }

    // ---- Дома ----

    /// Дом под коробку столкновений: size — её размеры, центр основания в начале координат
    /// Дверь смотрит на -Z. industrial — цех или склад: металл и кирпич, большие ворота
    public static GameObject House(Transform parent, Vector3 basePos, Quaternion rot, Vector3 size, System.Random rnd, bool industrial)
    {
        var k = new MeshKit();
        float w = size.x, h = size.y, d = size.z;
        bool brick = rnd.NextDouble() < 0.4;
        Material wall = brick ? Brick : industrial ? Metal(rnd.Next(4)) : Plaster(rnd.Next(4));
        Material trim = brick ? Concrete : Dark;
        float hw = w * 0.5f, hd = d * 0.5f;
        bool gable = industrial ? rnd.NextDouble() < 0.5 : h < 5.2f || rnd.NextDouble() < 0.75;
        float wallTop = gable ? h : h;

        k.Box(Concrete, new Vector3(0f, 0.20f, 0f), new Vector3(w + 0.16f, 0.40f, d + 0.16f), 2f, 0.85f);
        int floors = !industrial && h > 5.2f ? 2 : 1;
        float fh = wallTop / floors;
        const int doorSide = 0;

        for (int s = 0; s < 4; s++)
        {
            bool alongX = s % 2 == 0;
            float len = alongX ? w : d;
            Vector3 o = s == 0 ? new Vector3(-hw, 0f, -hd) : s == 1 ? new Vector3(hw, 0f, -hd) : s == 2 ? new Vector3(hw, 0f, hd) : new Vector3(-hw, 0f, hd);
            Vector3 r = s == 0 ? Vector3.right : s == 1 ? Vector3.forward : s == 2 ? Vector3.left : Vector3.back;
            Vector3 outN = Vector3.Cross(Vector3.up, r).normalized;
            k.Quad(wall, o, r * len, Vector3.up * wallTop * 0.35f, 2.6f, 0.62f, 1f, new Vector2(s * 0.37f, 0f));
            k.Quad(wall, o + Vector3.up * wallTop * 0.35f, r * len, Vector3.up * wallTop * 0.65f, 2.6f, 1f, 0.92f, new Vector2(s * 0.37f, wallTop * 0.35f / 2.6f));

            int bays = Mathf.Max(1, Mathf.FloorToInt((len - 0.8f) / (industrial ? 3.6f : 2.3f)));
            int doorBay = s == doorSide ? bays / 2 : -1;
            for (int f = 0; f < floors; f++)
            {
                for (int b = 0; b < bays; b++)
                {
                    Vector3 mid = o + r * (len * (b + 0.5f) / bays);
                    if (industrial && b == doorBay)
                    {
                        Opening(k, Metal(2), Dark, mid, r, outN, 3.0f, Mathf.Min(3.3f, h - 1f), false);
                        continue;
                    }
                    if (f == 0 && b == doorBay)
                    {
                        Opening(k, Door, trim, mid + Vector3.up * 0.12f, r, outN, 1.05f, 2.15f, false);
                        k.Box(Concrete, mid + outN * 0.42f + Vector3.up * 0.07f, Abs(r) * 1.7f + Abs(outN) * 0.84f + Vector3.up * 0.14f, 2f, 0.9f);
                        k.Box(Roof(1), mid + outN * 0.42f + Vector3.up * 2.52f, Abs(r) * 1.7f + Abs(outN) * 0.84f + Vector3.up * 0.06f, 1.5f, 0.9f, true);
                        continue;
                    }
                    if (rnd.NextDouble() < 0.14) continue;
                    float wh = Mathf.Min(1.35f, fh * 0.42f), ww = 1.12f;
                    Opening(k, Window, trim, mid + Vector3.up * (f * fh + fh * 0.34f), r, outN, ww, wh, true);
                }
            }
            // угловые доски или каменные углы
            k.Box(trim, o + Vector3.up * wallTop * 0.5f, new Vector3(0.20f, wallTop, 0.20f), 1.6f, 0.95f);
        }
        if (floors == 2) k.Box(trim, new Vector3(0f, fh, 0f), new Vector3(w + 0.14f, 0.16f, d + 0.14f), 2f, 0.95f, true);

        Material roof = Roof(rnd.Next(3));
        if (gable) GableRoof(k, roof, wall, w, d, wallTop);
        else
        {
            // плоская крыша с парапетом и вентиляцией
            k.Box(Concrete, new Vector3(0f, h + 0.04f, 0f), new Vector3(w + 0.3f, 0.18f, d + 0.3f), 2.4f, 0.95f, true);
            foreach (float sx in new[] { -1f, 1f }) k.Box(wall, new Vector3(sx * hw, h + 0.38f, 0f), new Vector3(0.26f, 0.5f, d + 0.26f), 2.4f, 0.9f);
            foreach (float sz in new[] { -1f, 1f }) k.Box(wall, new Vector3(0f, h + 0.38f, sz * hd), new Vector3(w + 0.26f, 0.5f, 0.26f), 2.4f, 0.9f);
            k.Box(Roof(1), new Vector3(w * 0.18f, h + 0.52f, d * 0.12f), new Vector3(1.1f, 0.8f, 0.9f), 1.4f, 0.8f);
            k.Box(Roof(1), new Vector3(-w * 0.22f, h + 0.72f, -d * 0.18f), new Vector3(0.32f, 1.2f, 0.32f), 1.4f, 0.7f);
        }
        return k.Build("Дом: вид", parent, basePos, rot);
    }

    private static Vector3 Abs(Vector3 a) => new Vector3(Mathf.Abs(a.x), Mathf.Abs(a.y), Mathf.Abs(a.z));

    /// Окно или дверь: утоплено в стену визуально за счёт толстой рамы и подоконника
    private static void Opening(MeshKit k, Material fill, Material trim, Vector3 p, Vector3 r, Vector3 n, float w, float h, bool sill)
    {
        k.Quad(fill, p - r * w * 0.5f + n * 0.02f, r * w, Vector3.up * h, 0f, 0.95f);
        Vector3 a = Abs(r), b = Abs(n);
        const float t = 0.10f, depth = 0.13f;
        k.Box(trim, p - r * (w * 0.5f + t * 0.5f) + Vector3.up * h * 0.5f + n * depth * 0.5f, a * t + b * depth + Vector3.up * (h + t), 1.4f, 0.9f);
        k.Box(trim, p + r * (w * 0.5f + t * 0.5f) + Vector3.up * h * 0.5f + n * depth * 0.5f, a * t + b * depth + Vector3.up * (h + t), 1.4f, 0.9f);
        k.Box(trim, p + Vector3.up * (h + t * 0.5f) + n * depth * 0.6f, a * (w + t * 2.6f) + b * depth * 1.2f + Vector3.up * t, 1.4f, 0.95f, true);
        if (sill) k.Box(Concrete, p - Vector3.up * 0.05f + n * 0.12f, a * (w + 0.34f) + b * 0.24f + Vector3.up * 0.09f, 1.6f, 0.95f, true);
    }

    private static void GableRoof(MeshKit k, Material roof, Material wall, float w, float d, float h)
    {
        // Конёк вдоль длинной стороны
        bool alongX = w >= d;
        float run = (alongX ? d : w) * 0.5f, len = alongX ? w : d;
        float rise = run * 0.62f;
        const float over = 0.45f;
        Vector3 L = alongX ? Vector3.right : Vector3.forward;
        Vector3 S = alongX ? Vector3.forward : Vector3.right;
        Vector3 top = Vector3.up * (h + rise);
        for (int i = -1; i <= 1; i += 2)
        {
            Vector3 eave = S * i * (run + over) + Vector3.up * (h - rise * over / run);
            Vector3 slope = top - eave;
            Vector3 along = L * (len + over * 2f);
            Vector3 o = eave - along * 0.5f;
            Vector3 outward = Vector3.Cross(slope, along);
            bool flip = outward.y < 0f;
            Vector3 thick = Vector3.up * 0.10f;
            if (flip) k.Quad(roof, o + along + thick, -along, slope, 2.2f, 0.95f, 1.05f);
            else k.Quad(roof, o + thick, along, slope, 2.2f, 0.95f, 1.05f);
            if (flip) k.Quad(Dark, o, along, slope, 2.2f, 0.45f);
            else k.Quad(Dark, o + along, -along, slope, 2.2f, 0.45f);
            // торец карниза
            Vector3 face = S * i;
            Vector3 er = Vector3.Cross(face, Vector3.up).normalized * along.magnitude;
            k.Quad(Dark, eave - er * 0.5f - Vector3.up * 0.10f, er, Vector3.up * 0.22f, 1.4f, 0.8f);
        }
        k.Box(roof, top + Vector3.up * 0.10f, Abs(L) * (len + over * 2f) + Abs(S) * 0.34f + Vector3.up * 0.08f, 2.2f, 1f, true);
        for (int e = -1; e <= 1; e += 2)
        {
            Vector3 c = L * e * len * 0.5f + Vector3.up * h;
            Vector3 a = c - S * run, b = c + S * run, t = c + Vector3.up * rise;
            Vector3 nr = Vector3.Cross(t - a, b - a);
            if (Vector3.Dot(nr, L * e) > 0f) k.Tri(wall, a, b, t, 2.6f, 0.95f);
            else k.Tri(wall, b, a, t, 2.6f, 0.95f);
        }
        // дымоход
        k.Box(Brick, L * len * 0.24f + S * run * 0.35f + Vector3.up * (h + rise * 0.85f), new Vector3(0.6f, 1.7f, 0.6f), 1.6f, 0.95f);
    }

    // ---- Укрытия ----

    /// Ящик или бетонный блок под коробку столкновений
    public static GameObject Cover(Transform parent, Vector3 basePos, Vector3 size, System.Random rnd, int kind = -1)
    {
        if (kind < 0) kind = rnd.Next(3);
        if (kind == 0)
        {
            GameObject bags = Prop("sandbags", Canvas, parent, basePos, Quaternion.identity, size);
            return bags;
        }
        var k = new MeshKit();
        if (kind == 1)
        {
            // армейский ящик: доски, рама и раскосы
            Vector3 c = Vector3.up * size.y * 0.5f;
            k.Box(Planks, c, size - Vector3.one * 0.10f, 1.5f, 0.85f);
            const float t = 0.13f;
            Vector3 h = size * 0.5f;
            foreach (float x in new[] { -1f, 1f })
                foreach (float z in new[] { -1f, 1f })
                    k.Box(Frame, new Vector3(x * (h.x - t * 0.5f), h.y, z * (h.z - t * 0.5f)), new Vector3(t, size.y, t), 1.1f, 1.25f);
            foreach (float y in new[] { t * 0.5f, size.y - t * 0.5f })
            {
                foreach (float z in new[] { -1f, 1f }) k.Box(Frame, new Vector3(0f, y, z * (h.z - t * 0.5f)), new Vector3(size.x, t, t), 1.1f, 1.2f, true);
                foreach (float x in new[] { -1f, 1f }) k.Box(Frame, new Vector3(x * (h.x - t * 0.5f), y, 0f), new Vector3(t, t, size.z), 1.1f, 1.2f, true);
            }
        }
        else
        {
            k.Box(Concrete, Vector3.up * size.y * 0.5f, size, 2.2f, 0.95f);
            k.Box(Concrete, Vector3.up * 0.12f, new Vector3(size.x + 0.14f, 0.24f, size.z + 0.14f), 2.2f, 0.75f);
        }
        return k.Build("Укрытие: вид", parent, basePos, Quaternion.identity);
    }

    /// Морской контейнер 6×2.6×2.4
    public static GameObject Container(Transform parent, Vector3 basePos, Quaternion rot, int tint)
    {
        var k = new MeshKit();
        Material m = Metal(tint), f = Metal(tint + 2);
        var s = new Vector3(6f, 2.6f, 2.4f);
        k.Box(m, Vector3.up * 1.36f, s - new Vector3(0.12f, 0.2f, 0.12f), 2f, 0.95f);
        foreach (float x in new[] { -1f, 1f })
            foreach (float z in new[] { -1f, 1f })
                k.Box(f, new Vector3(x * 2.93f, 1.3f, z * 1.13f), new Vector3(0.16f, 2.6f, 0.16f), 1.2f, 0.7f);
        foreach (float y in new[] { 0.10f, 2.52f })
        {
            foreach (float z in new[] { -1f, 1f }) k.Box(f, new Vector3(0f, y, z * 1.13f), new Vector3(5.9f, 0.18f, 0.15f), 1.2f, 0.7f, true);
            foreach (float x in new[] { -1f, 1f }) k.Box(f, new Vector3(x * 2.93f, y, 0f), new Vector3(0.15f, 0.18f, 2.2f), 1.2f, 0.7f, true);
        }
        for (int i = 0; i < 4; i++) k.Box(f, new Vector3(2.96f, 1.3f, -0.8f + i * 0.53f), new Vector3(0.05f, 2.3f, 0.05f), 1.2f, 1.1f);
        return k.Build("Контейнер: вид", parent, basePos, rot);
    }

    /// Бетонная стена с выбоинами
    public static GameObject Wall(Transform parent, Vector3 basePos, Quaternion rot, float length, float height)
    {
        var k = new MeshKit();
        k.Box(Concrete, Vector3.up * height * 0.5f, new Vector3(length, height, 0.30f), 2.4f, 0.92f);
        k.Box(Concrete, Vector3.up * (height + 0.05f), new Vector3(length + 0.1f, 0.12f, 0.42f), 2.4f, 1.02f, true);
        k.Box(Concrete, Vector3.up * 0.18f, new Vector3(length + 0.06f, 0.36f, 0.44f), 2.4f, 0.7f);
        int posts = Mathf.Max(2, Mathf.RoundToInt(length / 2.5f) + 1);
        for (int i = 0; i < posts; i++)
            k.Box(Concrete, new Vector3(-length * 0.5f + length * i / (posts - 1), height * 0.5f + 0.06f, 0f), new Vector3(0.34f, height + 0.16f, 0.46f), 2.4f, 0.95f);
        return k.Build("Стена: вид", parent, basePos, rot);
    }

    // ---- Природа ----

    public static GameObject Prop(string mesh, Material mat, Transform parent, Vector3 pos, Quaternion rot, Vector3 scale)
    {
        ArtLib.Load();
        var go = new GameObject(mesh);
        go.transform.SetParent(parent, false);
        go.transform.localPosition = pos;
        go.transform.localRotation = rot;
        go.transform.localScale = scale;
        go.AddComponent<MeshFilter>().sharedMesh = ArtLib.Meshes[mesh];
        go.AddComponent<MeshRenderer>().sharedMaterial = mat;
        return go;
    }

    public static void Tree(Transform parent, Vector3 pos, System.Random rnd)
    {
        ArtLib.Load();
        bool pine = rnd.NextDouble() < 0.55;
        string id = (pine ? "pine" : "tree") + rnd.Next(2);
        Material leaf = ArtLib.Foliage(pine ? "pine_d" : "leaf_d", pine ? 0.07f : 0.11f);
        var root = new GameObject("Дерево: вид");
        root.transform.SetParent(parent, false);
        root.transform.localPosition = pos;
        root.transform.localRotation = Quaternion.Euler(0f, (float)rnd.NextDouble() * 360f, 0f);
        root.transform.localScale = Vector3.one * (0.85f + (float)rnd.NextDouble() * 0.45f);
        Renderer w0 = Prop(id + "_w", Bark, root.transform, Vector3.zero, Quaternion.identity, Vector3.one).GetComponent<Renderer>();
        Renderer f0 = Prop(id + "_f", leaf, root.transform, Vector3.zero, Quaternion.identity, Vector3.one).GetComponent<Renderer>();
        Renderer w1 = Prop(id + "_w1", Bark, root.transform, Vector3.zero, Quaternion.identity, Vector3.one).GetComponent<Renderer>();
        Renderer f1 = Prop(id + "_f1", leaf, root.transform, Vector3.zero, Quaternion.identity, Vector3.one).GetComponent<Renderer>();
        w1.shadowCastingMode = ShadowCastingMode.Off;
        LODGroup g = root.AddComponent<LODGroup>();
        g.SetLODs(new[] { new LOD(0.24f, new[] { w0, f0 }), new LOD(0.022f, new[] { w1, f1 }) });
        g.size = 10f;
        g.localReferencePoint = Vector3.up * 5f;
    }

    public static void Boulder(Transform parent, Vector3 pos, Quaternion rot, Vector3 scale, int kind) =>
        Prop("rock" + kind % 3, Rock, parent, pos, rot, scale);

    public static void Bush(Transform parent, Vector3 pos, float yaw, float scale)
    {
        GameObject g = Prop("bush", ArtLib.Foliage("leaf_d", 0.11f), parent, pos, Quaternion.Euler(0f, yaw, 0f), Vector3.one * scale);
        LODGroup l = g.AddComponent<LODGroup>();
        l.SetLODs(new[] { new LOD(0.03f, new[] { g.GetComponent<Renderer>() }) });
        l.size = 1.6f;
    }

    // ---- Предметы на земле ----

    /// Модель предмета вместо цветного куба
    public static GameObject Item(ItemInstance item, Transform parent)
    {
        ArtLib.Load();
        string id = item.Def.Id;
        string mesh = id.StartsWith("ammo") ? "ammo" : id;
        bool gear = mesh == "vest" || mesh == "helmet";
        Material mat = gear ? ArtLib.Soldier(item.Grade == Rarity.Epic ? "black" : item.Grade == Rarity.Rare ? "tan" : "green") : ArtLib.Weapons();
        GameObject g = Prop(mesh, mat, parent, Vector3.zero, Quaternion.identity, Vector3.one);
        if (item.IsWeapon)
        {
            g.transform.localRotation = Quaternion.Euler(0f, 0f, 86f);
            g.transform.localPosition = new Vector3(0f, 0.035f, -0.15f);
            g.transform.localScale = Vector3.one * 1.15f;
        }
        else if (mesh == "vest")
        {
            g.transform.localRotation = Quaternion.Euler(-78f, 0f, 0f);
            g.transform.localPosition = new Vector3(0f, 0.24f, -0.2f);
        }
        return g;
    }
}
