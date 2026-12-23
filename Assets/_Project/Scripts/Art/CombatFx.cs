using System.Collections.Generic;
using UnityEngine;

/// Эффекты боя: вспышки, трассеры, дым, пыль, искры, следы пуль и звуки выстрелов.
/// Работает на запасе частиц, поэтому не создаёт объекты во время стрельбы.
public class CombatFx : MonoBehaviour
{
    private static CombatFx instance;

    private ParticleSystem flash, smoke, dust, sparks, tracers, shells, blood;
    private readonly List<Transform> holes = new List<Transform>();
    private int nextHole;

    /// Кто-то выстрелил: (стрелок, оружие). Нужно для списка событий и подсказки «откуда стреляют».
    public static event System.Action<Health, string, Vector3> Shot;

    public static CombatFx Get()
    {
        if (instance == null)
        {
            instance = new GameObject("Эффекты боя").AddComponent<CombatFx>();
            instance.Build();
        }
        return instance;
    }

    private void Build()
    {
        flash = System("Вспышки", ArtLib.Fx("fx_flash", true), 64, 0.045f, 0f, false);
        smoke = System("Дым", ArtLib.Fx("fx_smoke", false), 160, 0.9f, -0.03f, true);
        dust = System("Пыль", ArtLib.Fx("fx_smoke", false), 220, 1.1f, 0.05f, true);
        sparks = System("Искры", ArtLib.Fx("fx_soft", true), 260, 0.35f, 1f, false);
        tracers = System("Трассеры", ArtLib.Fx("fx_soft", true), 90, 0.3f, 0f, false);
        shells = System("Гильзы", ArtLib.Fx("fx_soft", false), 90, 0.9f, 1.4f, false);
        blood = System("Попадания", ArtLib.Fx("fx_smoke", false), 120, 0.4f, 0.5f, true);

        foreach (ParticleSystem p in new[] { sparks, tracers })
        {
            ParticleSystemRenderer r = p.GetComponent<ParticleSystemRenderer>();
            r.renderMode = ParticleSystemRenderMode.Stretch;
            r.velocityScale = p == tracers ? 0.018f : 0.035f;
            r.lengthScale = 1f;
        }

        Material hole = ArtLib.Fx("fx_hole", false);
        Mesh quad = Quad();
        for (int i = 0; i < 48; i++)
        {
            var go = new GameObject("След пули");
            go.transform.SetParent(transform, false);
            go.AddComponent<MeshFilter>().sharedMesh = quad;
            MeshRenderer mr = go.AddComponent<MeshRenderer>();
            mr.sharedMaterial = hole;
            mr.shadowCastingMode = UnityEngine.Rendering.ShadowCastingMode.Off;
            go.SetActive(false);
            holes.Add(go.transform);
        }
    }

    private static Mesh Quad()
    {
        var m = new Mesh { name = "Квадрат" };
        m.vertices = new[] { new Vector3(-0.5f, -0.5f, 0f), new Vector3(0.5f, -0.5f, 0f), new Vector3(-0.5f, 0.5f, 0f), new Vector3(0.5f, 0.5f, 0f) };
        m.uv = new[] { Vector2.zero, Vector2.right, Vector2.up, Vector2.one };
        m.colors32 = new[] { new Color32(255, 255, 255, 255), new Color32(255, 255, 255, 255), new Color32(255, 255, 255, 255), new Color32(255, 255, 255, 255) };
        m.triangles = new[] { 0, 2, 1, 1, 2, 3 };
        m.RecalculateBounds();
        return m;
    }

    private ParticleSystem System(string title, Material mat, int max, float life, float gravity, bool grow)
    {
        var go = new GameObject(title);
        go.transform.SetParent(transform, false);
        ParticleSystem p = go.AddComponent<ParticleSystem>();
        p.Stop(true, ParticleSystemStopBehavior.StopEmittingAndClear);
        ParticleSystem.MainModule main = p.main;
        main.playOnAwake = false;
        main.loop = false;
        main.maxParticles = max;
        main.startLifetime = life;
        main.startSpeed = 0f;
        main.gravityModifier = gravity;
        main.simulationSpace = ParticleSystemSimulationSpace.World;
        ParticleSystem.EmissionModule em = p.emission;
        em.enabled = false;
        ParticleSystem.ShapeModule sh = p.shape;
        sh.enabled = false;

        ParticleSystem.ColorOverLifetimeModule col = p.colorOverLifetime;
        col.enabled = true;
        var g = new Gradient();
        g.SetKeys(new[] { new GradientColorKey(Color.white, 0f), new GradientColorKey(Color.white, 1f) },
            new[] { new GradientAlphaKey(1f, 0f), new GradientAlphaKey(0.75f, 0.3f), new GradientAlphaKey(0f, 1f) });
        col.color = g;
        if (grow)
        {
            ParticleSystem.SizeOverLifetimeModule size = p.sizeOverLifetime;
            size.enabled = true;
            size.size = new ParticleSystem.MinMaxCurve(1f, new AnimationCurve(new Keyframe(0f, 0.35f), new Keyframe(0.35f, 0.8f), new Keyframe(1f, 1.4f)));
        }
        ParticleSystemRenderer r = go.GetComponent<ParticleSystemRenderer>();
        r.sharedMaterial = mat;
        r.shadowCastingMode = UnityEngine.Rendering.ShadowCastingMode.Off;
        r.receiveShadows = false;
        r.maxParticleSize = 3f;
        return p;
    }

    private static void Emit(ParticleSystem p, Vector3 pos, Vector3 vel, float size, float life, Color color)
    {
        var e = new ParticleSystem.EmitParams
        {
            position = pos,
            velocity = vel,
            startSize = size,
            startLifetime = life,
            startColor = color,
            rotation = Random.Range(0f, 360f),
        };
        p.Emit(e, 1);
    }

    /// Выстрел: вспышка у дула, дым, гильза и звук. scale — размер для вида от первого лица.
    public void Muzzle(Health shooter, string weapon, Vector3 muzzle, Vector3 dir, bool firstPerson, float scale)
    {
        float big = weapon == "shotgun" || weapon == "sniper" ? 1.5f : weapon == "pistol" ? 0.8f : 1f;
        Color fire = new Color(1f, 0.72f, 0.38f, 1f);
        Emit(flash, muzzle + dir * 0.05f * scale, Vector3.zero, 0.42f * big * scale, 0.05f, fire);
        Emit(flash, muzzle + dir * 0.16f * scale, Vector3.zero, 0.28f * big * scale, 0.04f, fire);
        for (int i = 0; i < 3; i++)
            Emit(smoke, muzzle + dir * (0.1f + 0.15f * i) * scale, dir * Random.Range(0.6f, 2f) * scale + Random.insideUnitSphere * 0.25f * scale,
                0.42f * big * scale, Random.Range(0.35f, 0.8f), new Color(0.62f, 0.6f, 0.57f, 0.20f));
        for (int i = 0; i < 4; i++)
            Emit(sparks, muzzle, (dir * 9f + Random.insideUnitSphere * 3.5f) * scale, 0.018f * scale, 0.12f, fire);

        if (firstPerson)
        {
            Sfx.Ui("shot_" + weapon, 0.75f);
        }
        else
        {
            Camera cam = Camera.main;
            float d = cam != null ? (cam.transform.position - muzzle).magnitude : 0f;
            if (d < 70f) Sfx.At("shot_" + weapon, muzzle, 1f, 130f);
            else Sfx.At("shot_far", muzzle, 0.8f, 420f);
        }
        Shot?.Invoke(shooter, weapon, muzzle);
    }

    public void Shell(Vector3 pos, Vector3 vel, float scale)
    {
        Emit(shells, pos, vel, 0.022f * scale, 0.7f, new Color(0.85f, 0.62f, 0.25f, 1f));
    }

    public void Tracer(Vector3 from, Vector3 to)
    {
        Vector3 d = to - from;
        float len = d.magnitude;
        if (len < 6f) return;
        const float speed = 320f;
        d /= len;
        Emit(tracers, from + d * 2f, d * speed, 0.045f, Mathf.Max(0.02f, (len - 4f) / speed), new Color(1f, 0.80f, 0.45f, 0.9f));

        // Пуля свистит рядом с камерой
        Camera cam = Camera.main;
        if (cam == null) return;
        Vector3 rel = cam.transform.position - from;
        float along = Vector3.Dot(rel, d);
        if (along > 8f && along < len && (rel - d * along).sqrMagnitude < 6f)
            Sfx.At("whiz", from + d * along + (rel - d * along) * 0.3f, 0.7f, 20f);
    }

    /// Попадание в стену или землю
    public void Impact(Vector3 point, Vector3 normal, Color tint, bool mark)
    {
        for (int i = 0; i < 5; i++)
            Emit(dust, point + normal * 0.05f, normal * Random.Range(0.6f, 2.6f) + Random.insideUnitSphere * 0.8f, Random.Range(0.25f, 0.6f), Random.Range(0.4f, 1.1f), tint);
        for (int i = 0; i < 5; i++)
            Emit(sparks, point, (normal + Random.insideUnitSphere * 0.9f) * Random.Range(3f, 8f), 0.014f, Random.Range(0.1f, 0.3f), new Color(1f, 0.75f, 0.4f, 0.9f));
        Sfx.At("impact", point, 0.6f, 40f);
        if (!mark) return;
        Transform h = holes[nextHole];
        nextHole = (nextHole + 1) % holes.Count;
        h.position = point + normal * 0.012f;
        h.rotation = Quaternion.LookRotation(-normal) * Quaternion.Euler(0f, 0f, Random.Range(0f, 360f));
        h.localScale = Vector3.one * Random.Range(0.10f, 0.15f);
        h.gameObject.SetActive(true);
    }

    /// Попадание в бойца: тёмное облачко пыли с формы, без крови
    public void HitBody(Vector3 point, Vector3 dir)
    {
        for (int i = 0; i < 4; i++)
            Emit(blood, point, -dir * Random.Range(0.4f, 1.6f) + Random.insideUnitSphere * 0.7f, Random.Range(0.16f, 0.34f), Random.Range(0.2f, 0.45f), new Color(0.30f, 0.22f, 0.18f, 0.55f));
        Sfx.At("flesh", point, 0.7f, 35f);
    }
}
