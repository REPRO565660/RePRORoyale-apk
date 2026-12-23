using System.Collections.Generic;
using UnityEngine;
using UnityEngine.Rendering;

/// Трава вокруг камеры: одинаковые пучки рисуются пачками (GPU instancing), без объектов в сцене.
public class GrassField : MonoBehaviour
{
    private const float Cell = 0.82f;
    private const int Batch = 500;

    public static float Radius = 30f;
    public float Half = 495f;
    public List<Vector3> Bare;          // точки интереса: там утоптано

    private Mesh mesh;
    private Material mat;
    private readonly List<Matrix4x4[]> batches = new List<Matrix4x4[]>();
    private readonly List<int> counts = new List<int>();
    private Vector2Int last = new Vector2Int(int.MinValue, 0);
    private float lastRadius;

    private void Start()
    {
        ArtLib.Load();
        mesh = ArtLib.Meshes["grass"];
        mat = ArtLib.Foliage("blades_d", 0.05f);
    }

    private void LateUpdate()
    {
        Camera cam = Camera.main;
        if (cam == null || mesh == null || !SystemInfo.supportsInstancing) return;
        Draw(cam.transform.position, null);
    }

    public void Draw(Vector3 eye, Camera only)
    {
        if (mesh == null) Start();
        if (Radius < 5f) return;
        mat.SetFloat("_FadeStart", Radius * 0.72f);
        mat.SetFloat("_FadeEnd", Radius);
        var c = new Vector2Int(Mathf.RoundToInt(eye.x / (Cell * 4f)), Mathf.RoundToInt(eye.z / (Cell * 4f)));
        if (c != last || !Mathf.Approximately(lastRadius, Radius)) Rebuild(c);
        for (int i = 0; i < batches.Count; i++)
            if (counts[i] > 0) Graphics.DrawMeshInstanced(mesh, 0, mat, batches[i], counts[i], null, ShadowCastingMode.Off, true, 0, only);
    }

    /// Для снимков в редакторе: пачки там копятся между кадрами, поэтому трава ставится объектами
    public GameObject Spawn(Vector3 eye)
    {
        if (mesh == null) Start();
        mat.SetFloat("_FadeStart", Radius * 0.72f);
        mat.SetFloat("_FadeEnd", Radius);
        Rebuild(new Vector2Int(Mathf.RoundToInt(eye.x / (Cell * 4f)), Mathf.RoundToInt(eye.z / (Cell * 4f))));
        var root = new GameObject("Трава");
        for (int b = 0; b < batches.Count; b++)
        {
            if (counts[b] == 0) continue;
            var parts = new CombineInstance[counts[b]];
            for (int i = 0; i < parts.Length; i++) parts[i] = new CombineInstance { mesh = mesh, transform = batches[b][i] };
            var all = new Mesh();
            all.CombineMeshes(parts, true, true);
            var go = new GameObject("Трава");
            go.transform.SetParent(root.transform, false);
            go.AddComponent<MeshFilter>().sharedMesh = all;
            MeshRenderer r = go.AddComponent<MeshRenderer>();
            r.sharedMaterial = mat;
            r.shadowCastingMode = ShadowCastingMode.Off;
        }
        return root;
    }

    private void Rebuild(Vector2Int c)
    {
        last = c;
        lastRadius = Radius;
        for (int i = 0; i < counts.Count; i++) counts[i] = 0;
        int n = Mathf.CeilToInt(Radius / Cell), ox = c.x * 4, oz = c.y * 4, b = 0;
        for (int z = -n; z <= n; z++)
        {
            for (int x = -n; x <= n; x++)
            {
                if (x * x + z * z > n * n) continue;
                int gx = ox + x, gz = oz + z;
                uint h = Hash(gx, gz);
                float r0 = (h & 255) / 255f, r1 = ((h >> 8) & 255) / 255f, r2 = ((h >> 16) & 255) / 255f, r3 = ((h >> 24) & 255) / 255f;
                float px = (gx + r0) * Cell, pz = (gz + r1) * Cell;
                if (Mathf.Abs(px) > Half || Mathf.Abs(pz) > Half) continue;
                // Те же пятна грунта, что и на земле: на них трава редкая
                float dirt = Mathf.PerlinNoise(px * 0.013f + 7f, pz * 0.013f + 3f);
                if (dirt > 0.52f + r2 * 0.3f) continue;
                bool skip = false;
                if (Bare != null)
                    foreach (Vector3 p in Bare)
                        if ((px - p.x) * (px - p.x) + (pz - p.z) * (pz - p.z) < (18f + r3 * 26f) * (18f + r3 * 26f)) { skip = true; break; }
                if (skip || Roads.At(px, pz) > 0.22f) continue;

                while (b >= batches.Count) { batches.Add(new Matrix4x4[Batch]); counts.Add(0); }
                // Крупные пятна: где-то трава по колено, где-то низкая
                float s = (0.62f + r3 * 0.55f) * (0.75f + 0.7f * Mathf.PerlinNoise(px * 0.06f + 31f, pz * 0.06f + 5f));
                batches[b][counts[b]++] = Matrix4x4.TRS(new Vector3(px, -0.03f, pz), Quaternion.Euler(0f, r2 * 360f, 0f), new Vector3(s, s * (0.7f + r0 * 0.6f), s));
                if (counts[b] >= Batch) b++;
            }
        }
    }

    private static uint Hash(int x, int y)
    {
        unchecked
        {
            uint h = (uint)(x * 374761393 + y * 668265263);
            h = (h ^ (h >> 13)) * 1274126177u;
            h ^= h >> 16;
            return h * 2654435761u;
        }
    }
}
