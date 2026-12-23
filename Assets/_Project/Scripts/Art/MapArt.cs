using System.Collections.Generic;
using UnityEngine;

/// Карта острова: рисуется один раз при постройке, как снимок сверху. Дороги, крыши, деревья, контейнеры — настоящие места.
public static class MapArt
{
    public const int Res = 1536;

    public enum Kind : byte { House, Plant, Container, Tree, Rock }

    public struct Mark
    {
        public Kind Kind;
        public Vector2 Pos, Size;      // метры
        public float Yaw;              // градусы
    }

    public static readonly List<Mark> Marks = new List<Mark>();
    public static Texture2D Map { get; private set; }
    /// Сторона острова в метрах
    public static float Size { get; private set; } = 1000f;

    public static void Add(Kind kind, Vector3 p, float yaw, float w, float d) =>
        Marks.Add(new Mark { Kind = kind, Pos = new Vector2(p.x, p.z), Yaw = yaw, Size = new Vector2(w, d) });

    private static int painted;

    public static void Build(float size, List<Vector3> pois)
    {
        // Остров всегда один и тот же: рисуем карту один раз за запуск игры
        if (Map != null && Mathf.Approximately(Size, size) && painted == Marks.Count) return;
        Size = size;
        painted = Marks.Count;
        if (Map == null) Map = new Texture2D(Res, Res, TextureFormat.RGBA32, true) { name = "Карта", wrapMode = TextureWrapMode.Clamp };
        Map.SetPixels32(Paint(Res, size, pois));
        Map.Apply(true, false);
    }

    /// Вся картинка: земля, дороги, тени, предметы
    public static Color32[] Paint(int res, float size, List<Vector3> pois)
    {
        var px = new Color[res * res];
        float m = size / res;
        var dry = new Color(0.47f, 0.45f, 0.29f);
        var green = new Color(0.30f, 0.36f, 0.19f);
        var dirt = new Color(0.55f, 0.47f, 0.34f);
        var road = new Color(0.78f, 0.69f, 0.52f);
        for (int y = 0; y < res; y++)
        {
            float wz = ((y + 0.5f) / res - 0.5f) * size;
            for (int x = 0; x < res; x++)
            {
                float wx = ((x + 0.5f) / res - 0.5f) * size;
                float big = Noise(wx * 0.011f + 40f, wz * 0.011f + 7f), mid = Noise(wx * 0.05f, wz * 0.05f), fine = Noise(wx * 0.6f, wz * 0.6f);
                Color c = Color.Lerp(green, dry, Mathf.Clamp01(big * 0.95f + mid * 0.35f - 0.18f));
                // Утоптанная земля в посёлках
                float bare = 0f;
                foreach (Vector3 p in pois)
                {
                    float dx = wx - p.x, dz = wz - p.z;
                    bare = Mathf.Max(bare, 1f - Mathf.InverseLerp(12f, 66f, Mathf.Sqrt(dx * dx + dz * dz) + (mid - 0.5f) * 26f));
                }
                c = Color.Lerp(c, dirt, bare * 0.45f);
                float r = Roads.At(wx, wz);
                if (r > 0f) c = Color.Lerp(Color.Lerp(c, new Color(0.24f, 0.21f, 0.14f), Mathf.Clamp01(r * 4f) * 0.6f), road, Mathf.InverseLerp(0.25f, 0.7f, r));
                c *= 0.90f + fine * 0.2f;
                // Края темнее: там стоят горы
                float edge = Mathf.Max(Mathf.Abs(wx), Mathf.Abs(wz)) / (size * 0.5f);
                c *= 1f - 0.45f * Mathf.InverseLerp(0.93f, 1f, edge);
                px[y * res + x] = c;
            }
        }

        var sun = new Vector2(1.7f, -1.7f);
        foreach (Mark k in Marks) if (k.Kind == Kind.Rock) Disc(px, res, m, k.Pos, k.Size.x * 0.5f, new Color(0.52f, 0.50f, 0.46f), 1f);
        foreach (Mark k in Marks) if (k.Kind == Kind.Tree) Disc(px, res, m, k.Pos + sun * 0.8f, 2.7f, Color.black, 0.35f);
        foreach (Mark k in Marks)
        {
            if (k.Kind != Kind.Tree) continue;
            float n = Noise(k.Pos.x * 3.1f, k.Pos.y * 3.1f);
            Disc(px, res, m, k.Pos, 2.1f + n * 0.9f, Color.Lerp(new Color(0.13f, 0.21f, 0.10f), new Color(0.24f, 0.32f, 0.13f), n), 1f);
            Disc(px, res, m, k.Pos - sun * 0.35f, 1.1f, new Color(0.36f, 0.44f, 0.20f), 0.7f);
        }
        foreach (Mark k in Marks) if (k.Kind <= Kind.Container) Box(px, res, m, k, sun * (k.Kind == Kind.Container ? 0.8f : 1.5f), Color.black, 0.45f, false);
        foreach (Mark k in Marks) if (k.Kind <= Kind.Container) Box(px, res, m, k, Vector2.zero, Roof(k), 1f, true);

        var o = new Color32[px.Length];
        for (int i = 0; i < px.Length; i++) { Color c = px[i]; c.a = 1f; o[i] = c; }
        return o;
    }

    private static Color Roof(Mark k)
    {
        float n = Noise(k.Pos.x * 7.7f, k.Pos.y * 5.3f);
        if (k.Kind == Kind.Container) return n < 0.4f ? new Color(0.62f, 0.27f, 0.17f) : n < 0.6f ? new Color(0.20f, 0.36f, 0.50f) : new Color(0.55f, 0.50f, 0.26f);
        if (k.Kind == Kind.Plant) return Color.Lerp(new Color(0.60f, 0.62f, 0.62f), new Color(0.45f, 0.49f, 0.52f), n);
        return Color.Lerp(new Color(0.60f, 0.30f, 0.20f), new Color(0.47f, 0.42f, 0.38f), Mathf.InverseLerp(0.35f, 0.65f, n));
    }

    private static void Disc(Color[] px, int res, float m, Vector2 at, float r, Color c, float alpha)
    {
        Bounds2(res, m, at, r + m, out int x0, out int x1, out int y0, out int y1);
        float half = res * m * 0.5f;
        for (int y = y0; y <= y1; y++)
        {
            for (int x = x0; x <= x1; x++)
            {
                float dx = (x + 0.5f) * m - half - at.x, dy = (y + 0.5f) * m - half - at.y;
                float a = Mathf.Clamp01(0.5f + (r - Mathf.Sqrt(dx * dx + dy * dy)) / m) * alpha;
                if (a > 0f) px[y * res + x] = Color.Lerp(px[y * res + x], c, a);
            }
        }
    }

    /// Крыша: два ската, конёк вдоль длинной стороны
    private static void Box(Color[] px, int res, float m, Mark k, Vector2 shift, Color c, float alpha, bool roof)
    {
        Vector2 at = k.Pos + shift;
        float a = k.Yaw * Mathf.Deg2Rad, cs = Mathf.Cos(a), sn = Mathf.Sin(a);
        float w = k.Size.x * 0.5f, d = k.Size.y * 0.5f, half = res * m * 0.5f;
        Bounds2(res, m, at, Mathf.Sqrt(w * w + d * d) + m, out int x0, out int x1, out int y0, out int y1);
        for (int y = y0; y <= y1; y++)
        {
            for (int x = x0; x <= x1; x++)
            {
                float dx = (x + 0.5f) * m - half - at.x, dz = (y + 0.5f) * m - half - at.y;
                float lx = dx * cs - dz * sn, lz = dx * sn + dz * cs;      // поворот вокруг вертикали, как в Unity
                float cover = Mathf.Clamp01(0.5f + Mathf.Min(w - Mathf.Abs(lx), d - Mathf.Abs(lz)) / m) * alpha;
                if (cover <= 0f) continue;
                Color t = c;
                if (roof)
                {
                    bool along = w >= d;
                    float across = along ? lz : lx;
                    // Скат, обращённый к солнцу, светлее
                    float nx = along ? sn : cs, nz = along ? cs : -sn;
                    float lit = Mathf.Sign(across) * (-nx + nz) * 0.7071f;
                    t *= 1f + 0.20f * lit;
                    if (Mathf.Abs(across) < m * 0.6f) t *= 1.18f;
                }
                px[y * res + x] = Color.Lerp(px[y * res + x], t, cover);
            }
        }
    }

    private static void Bounds2(int res, float m, Vector2 at, float r, out int x0, out int x1, out int y0, out int y1)
    {
        float half = res * m * 0.5f;
        x0 = Mathf.Clamp((int)((at.x - r + half) / m), 0, res - 1);
        x1 = Mathf.Clamp((int)((at.x + r + half) / m) + 1, 0, res - 1);
        y0 = Mathf.Clamp((int)((at.y - r + half) / m), 0, res - 1);
        y1 = Mathf.Clamp((int)((at.y + r + half) / m) + 1, 0, res - 1);
    }

    /// Плавный шум 0…1
    private static float Noise(float x, float y)
    {
        int ix = Mathf.FloorToInt(x), iy = Mathf.FloorToInt(y);
        float fx = x - ix, fy = y - iy;
        fx = fx * fx * (3f - 2f * fx);
        fy = fy * fy * (3f - 2f * fy);
        return Mathf.Lerp(Mathf.Lerp(Hash(ix, iy), Hash(ix + 1, iy), fx), Mathf.Lerp(Hash(ix, iy + 1), Hash(ix + 1, iy + 1), fx), fy);
    }

    private static float Hash(int x, int y)
    {
        unchecked
        {
            uint h = (uint)(x * 374761393 + y * 668265263);
            h = (h ^ (h >> 13)) * 1274126177u;
            return ((h ^ (h >> 16)) & 0xffff) / 65535f;
        }
    }
}
