using System.Collections.Generic;
using System.IO;
using UnityEngine;

/// Кость скелета: имя, родитель и положение в позе покоя (поворот в покое нулевой).
public class ArtBone
{
    public string Name;
    public int Parent;
    public Vector3 Head;
}

/// Анимация: кадры с поворотами костей относительно родителя. Последняя «кость» — оружие в правой кисти.
public class ArtClip
{
    public float Length;
    public bool Loop;
    public int Frames;
    public int Stride;
    public Quaternion[] Rot;
    public Vector3[] Hip;
    public Vector3[] Weapon;

    /// Записывает позу в dst. t: 0..1
    public void Sample(float t, ArtPose dst)
    {
        t = Loop ? Mathf.Repeat(t, 1f) : Mathf.Clamp01(t);
        float f = Loop ? t * Frames : t * (Frames - 1);
        int a = Mathf.Min((int)f, Frames - 1);
        int b = Loop ? (a + 1) % Frames : Mathf.Min(a + 1, Frames - 1);
        float k = f - a;
        int ia = a * Stride, ib = b * Stride;
        for (int i = 0; i < Stride; i++) dst.Rot[i] = Quaternion.LerpUnclamped(Rot[ia + i], Rot[ib + i], k);
        dst.Hip = Vector3.LerpUnclamped(Hip[a], Hip[b], k);
        dst.Weapon = Vector3.LerpUnclamped(Weapon[a], Weapon[b], k);
    }
}

public class ArtPose
{
    public readonly Quaternion[] Rot;
    public Vector3 Hip;
    public Vector3 Weapon;

    public ArtPose(int stride) { Rot = new Quaternion[stride]; }

    public void Copy(ArtPose p)
    {
        System.Array.Copy(p.Rot, Rot, Rot.Length);
        Hip = p.Hip;
        Weapon = p.Weapon;
    }

    public void Blend(ArtPose p, float w)
    {
        if (w <= 0f) return;
        for (int i = 0; i < Rot.Length; i++) Rot[i] = Quaternion.Lerp(Rot[i], p.Rot[i], w);
        Hip = Vector3.Lerp(Hip, p.Hip, w);
        Weapon = Vector3.Lerp(Weapon, p.Weapon, w);
    }

    /// Только руки и оружие
    public void BlendArms(ArtPose p, float w, bool[] arms)
    {
        if (w <= 0f) return;
        for (int i = 0; i < Rot.Length; i++)
            if (arms[i]) Rot[i] = Quaternion.Lerp(Rot[i], p.Rot[i], w);
        Weapon = Vector3.Lerp(Weapon, p.Weapon, w);
    }
}

/// Модели, анимации, материалы и звуки игры. Всё лежит в Resources/Art и загружается один раз.
/// Формат .bytes собирает скрипт tools/art/export.py.
public static class ArtLib
{
    private const int Magic = 0x314b5052;

    public static ArtBone[] Bones { get; private set; }
    public static Vector3 Eye { get; private set; }
    public static bool[] ArmMask { get; private set; }
    public static readonly Dictionary<string, Mesh> Meshes = new Dictionary<string, Mesh>();
    public static readonly Dictionary<string, ArtClip> Clips = new Dictionary<string, ArtClip>();

    private static readonly Dictionary<string, Material> materials = new Dictionary<string, Material>();
    private static readonly Dictionary<string, AudioClip> sounds = new Dictionary<string, AudioClip>();
    private static bool loaded;

    public static int BoneIndex(string name)
    {
        for (int i = 0; i < Bones.Length; i++)
            if (Bones[i].Name == name) return i;
        return -1;
    }

    public static void Load()
    {
        if (loaded && Meshes.Count > 0 && Meshes["lod0"] != null) return;
        loaded = true;
        Meshes.Clear();
        Clips.Clear();
        materials.Clear();
        ReadSoldier(Bytes("soldier"));
        ReadProps(Bytes("props"));
    }

    private static byte[] Bytes(string name)
    {
        TextAsset a = Resources.Load<TextAsset>("Art/" + name);
        if (a == null) throw new FileNotFoundException("Нет ресурса Art/" + name);
        byte[] b = a.bytes;
        Resources.UnloadAsset(a);
        return b;
    }

    private static void ReadSoldier(byte[] data)
    {
        using var r = new BinaryReader(new MemoryStream(data));
        Check(r.ReadInt32());
        int n = r.ReadInt32();
        Bones = new ArtBone[n];
        ArmMask = new bool[n + 1];
        var bind = new Matrix4x4[n];
        for (int i = 0; i < n; i++)
        {
            Bones[i] = new ArtBone { Name = r.ReadString(), Parent = r.ReadInt32(), Head = Vec(r) };
            bind[i] = Matrix4x4.Translate(-Bones[i].Head);
            string s = Bones[i].Name;
            ArmMask[i] = s.StartsWith("Clav") || s.StartsWith("Arm") || s.StartsWith("Fore") || s.StartsWith("Hand")
                || s.StartsWith("Thumb") || s.StartsWith("Index") || s.StartsWith("Mid");
        }
        ArmMask[n] = true;
        Eye = Vec(r);

        int meshes = r.ReadInt32();
        for (int i = 0; i < meshes; i++)
        {
            Mesh m = ReadMesh(r);
            m.bindposes = bind;
        }

        int clips = r.ReadInt32();
        int stride = n + 1;
        for (int c = 0; c < clips; c++)
        {
            string name = r.ReadString();
            var clip = new ArtClip { Length = r.ReadSingle(), Loop = r.ReadInt32() != 0, Frames = r.ReadInt32(), Stride = stride };
            clip.Rot = new Quaternion[clip.Frames * stride];
            clip.Hip = new Vector3[clip.Frames];
            clip.Weapon = new Vector3[clip.Frames];
            for (int f = 0; f < clip.Frames; f++)
            {
                clip.Hip[f] = Vec(r);
                clip.Weapon[f] = Vec(r);
                for (int i = 0; i < stride; i++)
                {
                    const float k = 1f / 32767f;
                    clip.Rot[f * stride + i] = new Quaternion(r.ReadInt16() * k, r.ReadInt16() * k, r.ReadInt16() * k, r.ReadInt16() * k);
                }
            }
            Clips[name] = clip;
        }
    }

    private static void ReadProps(byte[] data)
    {
        using var r = new BinaryReader(new MemoryStream(data));
        Check(r.ReadInt32());
        int count = r.ReadInt32();
        for (int i = 0; i < count; i++) ReadMesh(r);
    }

    private static void Check(int magic)
    {
        if (magic != Magic) throw new InvalidDataException("Неверный формат файла моделей");
    }

    private static Vector3 Vec(BinaryReader r) => new Vector3(r.ReadSingle(), r.ReadSingle(), r.ReadSingle());

    private static float[] Floats(BinaryReader r, int n)
    {
        var f = new float[n];
        System.Buffer.BlockCopy(r.ReadBytes(n * 4), 0, f, 0, n * 4);
        return f;
    }

    private static Vector3[] Vec3s(BinaryReader r, int n)
    {
        float[] f = Floats(r, n * 3);
        var v = new Vector3[n];
        for (int i = 0; i < n; i++) v[i] = new Vector3(f[i * 3], f[i * 3 + 1], f[i * 3 + 2]);
        return v;
    }

    private static Mesh ReadMesh(BinaryReader r)
    {
        string name = r.ReadString();
        int nv = r.ReadInt32(), nt = r.ReadInt32(), flags = r.ReadInt32();
        var m = new Mesh { name = name };
        m.vertices = Vec3s(r, nv);
        m.normals = Vec3s(r, nv);

        float[] uvf = Floats(r, nv * 2);
        var uv = new Vector2[nv];
        for (int i = 0; i < nv; i++) uv[i] = new Vector2(uvf[i * 2], uvf[i * 2 + 1]);
        m.uv = uv;

        if ((flags & 1) != 0)
        {
            float[] t = Floats(r, nv * 4);
            var tan = new Vector4[nv];
            for (int i = 0; i < nv; i++) tan[i] = new Vector4(t[i * 4], t[i * 4 + 1], t[i * 4 + 2], t[i * 4 + 3]);
            m.tangents = tan;
        }

        // Яркость 1 хранится как 200, чтобы оставался запас вверх
        var col = new Color32[nv];
        if ((flags & 2) != 0)
        {
            byte[] c = r.ReadBytes(nv * 4);
            for (int i = 0; i < nv; i++) col[i] = new Color32(c[i * 4], c[i * 4 + 1], c[i * 4 + 2], c[i * 4 + 3]);
        }
        else
        {
            for (int i = 0; i < nv; i++) col[i] = new Color32(200, 200, 200, 0);
        }
        m.colors32 = col;

        if ((flags & 4) != 0)
        {
            byte[] bi = r.ReadBytes(nv * 4);
            float[] bw = Floats(r, nv * 4);
            var w = new BoneWeight[nv];
            for (int i = 0; i < nv; i++)
            {
                int k = i * 4;
                w[i] = new BoneWeight
                {
                    boneIndex0 = bi[k], boneIndex1 = bi[k + 1], boneIndex2 = bi[k + 2], boneIndex3 = bi[k + 3],
                    weight0 = bw[k], weight1 = bw[k + 1], weight2 = bw[k + 2], weight3 = bw[k + 3],
                };
            }
            m.boneWeights = w;
        }

        byte[] tb = r.ReadBytes(nt * 6);
        if (nt % 2 != 0) r.ReadInt16();
        var tri = new int[nt * 3];
        for (int i = 0; i < tri.Length; i++) tri[i] = tb[i * 2] | (tb[i * 2 + 1] << 8);
        m.triangles = tri;
        m.RecalculateBounds();
        Meshes[name] = m;
        return m;
    }

    // ---- Материалы ----

    public static Texture2D Tex(string name) => Resources.Load<Texture2D>("Art/Tex/" + name);

    /// Непрозрачный материал: цвет, рельеф, гладкость. alphaSmooth — гладкость берётся из альфы картинки.
    public static Material Lit(string key, string tex, string normal, Color color, float smooth = 0.2f, float metal = 0f, bool alphaSmooth = false, float bump = 1f)
    {
        if (materials.TryGetValue(key, out Material m) && m != null) return m;
        m = new Material(Resources.Load<Shader>("Shaders/ReproLit")) { name = key, enableInstancing = true };
        m.SetTexture("_MainTex", Tex(tex));
        if (normal != null) m.SetTexture("_BumpMap", Tex(normal));
        m.SetColor("_Color", color);
        m.SetFloat("_Smooth", smooth);
        m.SetFloat("_Metal", metal);
        m.SetFloat("_AlphaSmooth", alphaSmooth ? 1f : 0f);
        m.SetFloat("_Bump", normal != null ? bump : 0f);
        materials[key] = m;
        return m;
    }

    public static Material Foliage(string tex, float wind)
    {
        if (materials.TryGetValue(tex, out Material m) && m != null) return m;
        m = new Material(Resources.Load<Shader>("Shaders/ReproFoliage")) { name = tex, enableInstancing = true };
        m.SetTexture("_MainTex", Tex(tex));
        m.SetFloat("_Wind", wind);
        // Цвет листвы подогнан под землю и свет, иначе зелень кислотная
        m.SetColor("_Color", tex == "blades_d" ? new Color(0.80f, 0.79f, 0.82f) : tex == "leaf_d" ? new Color(0.76f, 0.74f, 0.88f) : new Color(1.05f, 1.02f, 1.05f));
        materials[tex] = m;
        return m;
    }

    /// Прозрачный материал эффектов. additive — светящийся (вспышки, трассеры).
    public static Material Fx(string tex, bool additive)
    {
        string key = tex + (additive ? "+" : "");
        if (materials.TryGetValue(key, out Material m) && m != null) return m;
        m = new Material(Resources.Load<Shader>("Shaders/ReproFx")) { name = key };
        m.SetTexture("_MainTex", Tex(tex));
        m.SetFloat("_Dst", (float)(additive ? UnityEngine.Rendering.BlendMode.One : UnityEngine.Rendering.BlendMode.OneMinusSrcAlpha));
        materials[key] = m;
        return m;
    }

    /// Ткань на снимках темнее настоящей: множитель поднимает её до яркости живой формы
    public static Material Soldier(string theme)
    {
        float k = theme == "black" ? 1.62f : theme == "green" ? 1.36f : 1.20f;
        return Lit("soldier_" + theme, "soldier_" + theme, "soldier_n", new Color(k, k, k), 0.80f, 0f, true);
    }
    public static Material Weapons() => Lit("weapons", "weapons_d", null, Color.white, 1f, 0.75f, true);

    // ---- Звуки ----

    public static AudioClip Sound(string name)
    {
        if (sounds.TryGetValue(name, out AudioClip c) && c != null) return c;
        c = Resources.Load<AudioClip>("Art/Audio/" + name);
        sounds[name] = c;
        return c;
    }

    public static Sprite Icon(string name) => Resources.Load<Sprite>("Art/Ui/" + name);
}
