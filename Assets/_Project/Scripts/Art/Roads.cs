using System.Collections.Generic;
using UnityEngine;

/// Сеть грунтовых дорог между точками интереса. Дорога проходит через центр посёлка — вдоль неё стоят дома.
/// Карта дорог хранится картинкой: по ней рисуется земля, пропускается трава и расставляются предметы.
public static class Roads
{
    private const int Res = 1024;
    private const float Step = 3f;
    private const float Straight = 66f;      // столько метров от центра посёлка дорога идёт прямо

    public static readonly List<List<Vector3>> Lines = new List<List<Vector3>>();
    public static Texture2D Map { get; private set; }

    private static readonly List<List<Vector3>> dirs = new List<List<Vector3>>();
    private static byte[] map;
    private static float size = 1f;

    /// Направления улиц, которые выходят из точки интереса
    public static List<Vector3> Streets(int poi) => dirs[poi];

    /// 1 — середина дороги, 0 — вне её
    public static float At(float x, float z)
    {
        if (map == null) return 0f;
        int px = (int)((x / size + 0.5f) * Res), pz = (int)((z / size + 0.5f) * Res);
        return px < 0 || pz < 0 || px >= Res || pz >= Res ? 0f : map[pz * Res + px] / 255f;
    }

    public static void Clear()
    {
        map = null;
        Lines.Clear();
        dirs.Clear();
    }

    public static void Build(List<Vector3> pois, float islandSize, System.Random rnd)
    {
        size = islandSize;
        map = new byte[Res * Res];
        Lines.Clear();
        dirs.Clear();
        foreach (Vector3 _ in pois) dirs.Add(new List<Vector3>());

        // Каждая новая точка соединяется с ближайшей уже связанной
        var linked = new List<int> { 0 };
        while (linked.Count < pois.Count)
        {
            int a = -1, b = -1;
            float best = float.MaxValue;
            foreach (int i in linked)
            {
                for (int j = 0; j < pois.Count; j++)
                {
                    if (linked.Contains(j)) continue;
                    float d = (pois[i] - pois[j]).sqrMagnitude;
                    if (d < best) { best = d; a = i; b = j; }
                }
            }
            linked.Add(b);
            Link(pois[a], pois[b], (float)rnd.NextDouble() * 2f - 1f);
            Vector3 dir = (pois[b] - pois[a]).normalized;
            dirs[a].Add(dir);
            dirs[b].Add(-dir);
        }

        // Тупиковый посёлок: улица продолжается и в другую сторону
        for (int i = 0; i < pois.Count; i++)
        {
            if (dirs[i].Count != 1) continue;
            Vector3 d = -dirs[i][0];
            var line = new List<Vector3>();
            for (float s = 0f; s <= Straight; s += Step) line.Add(pois[i] + d * s);
            Add(line);
            dirs[i].Add(d);
        }

        Map = new Texture2D(Res, Res, TextureFormat.R8, true, true) { name = "Дороги", wrapMode = TextureWrapMode.Clamp };
        Map.SetPixelData(map, 0);
        Map.Apply(true, false);
    }

    private static void Link(Vector3 a, Vector3 b, float bend)
    {
        float len = Vector3.Distance(a, b);
        Vector3 dir = (b - a) / len, side = Vector3.Cross(Vector3.up, dir);
        float amp = Mathf.Min(len * 0.12f, 34f) * bend;
        var line = new List<Vector3>();
        for (float s = 0f; s < len; s += Step)
        {
            float w = Mathf.SmoothStep(0f, 1f, Mathf.InverseLerp(Straight, Straight + 60f, Mathf.Min(s, len - s)));
            line.Add(a + dir * s + side * amp * Mathf.Sin(s / len * Mathf.PI) * w);
        }
        line.Add(b);
        Add(line);
    }

    private static void Add(List<Vector3> line)
    {
        Lines.Add(line);
        float px = size / Res;
        const float inner = 2.3f, outer = 4.3f;
        int r = Mathf.CeilToInt(outer / px);
        for (int i = 0; i + 1 < line.Count; i++)
        {
            for (int k = 0; k < 3; k++)
            {
                Vector3 p = Vector3.Lerp(line[i], line[i + 1], k / 3f);
                int cx = (int)((p.x / size + 0.5f) * Res), cz = (int)((p.z / size + 0.5f) * Res);
                for (int z = Mathf.Max(0, cz - r); z <= Mathf.Min(Res - 1, cz + r); z++)
                {
                    for (int x = Mathf.Max(0, cx - r); x <= Mathf.Min(Res - 1, cx + r); x++)
                    {
                        float dx = ((x + 0.5f) / Res - 0.5f) * size - p.x, dz = ((z + 0.5f) / Res - 0.5f) * size - p.z;
                        float v = 1f - Mathf.SmoothStep(0f, 1f, Mathf.InverseLerp(inner, outer, Mathf.Sqrt(dx * dx + dz * dz)));
                        byte q = (byte)(v * 255f);
                        if (q > map[z * Res + x]) map[z * Res + x] = q;
                    }
                }
            }
        }
    }
}
