using UnityEngine;
using UnityEngine.AI;
using UnityEngine.Rendering;

/// Внешний вид бойца: скелет, три уровня детализации, оружие в руках и анимация по движению.
/// Не решает ничего в игре: читает положение, здоровье и оружие персонажа.
public class SoldierModel : MonoBehaviour
{
    public Health Health { get; private set; }
    public bool Aiming;                    // целится: ствол поднят и следует за Pitch
    public float Pitch;                    // наклон взгляда в градусах, вниз — плюс
    public bool Crouching;
    public string WeaponId { get; private set; } = "";
    public Transform Muzzle { get; private set; }
    public bool Dead { get; private set; }
    public bool Hidden { get; private set; }

    private Transform model;
    private Transform[] bones;
    private Transform weaponBone;
    private MeshFilter weaponMesh;
    private MeshRenderer weaponRenderer;
    private SkinnedMeshRenderer[] skins;
    private Weapon weapon;
    private ThirdPersonController controller;

    private ArtPose pose, tmp, up;
    private int spine, chest, neck, head;
    private Vector3 lastPos;
    private Vector3 velocity;
    private float phase, idleTime, aimW, reloadW, reloadT, crouchW, airW, kick, flinch, aimUntil, deathT, stepAcc;
    private float reloadLength = 1f;
    private bool reloading, deathBack;
    private int frameOffset;
    private Quaternion flinchAxis = Quaternion.identity;

    public static SoldierModel Attach(GameObject root, Health health, string theme)
    {
        ArtLib.Load();
        SoldierModel s = root.AddComponent<SoldierModel>();
        s.Health = health;
        s.Build(theme);
        return s;
    }

    /// Создаёт скелет под parent. Используется и бойцом, и руками от первого лица.
    public static Transform[] BuildBones(Transform parent, out Transform weaponBone)
    {
        ArtBone[] defs = ArtLib.Bones;
        var t = new Transform[defs.Length];
        for (int i = 0; i < defs.Length; i++)
        {
            t[i] = new GameObject(defs[i].Name).transform;
            bool top = defs[i].Parent < 0;
            t[i].SetParent(top ? parent : t[defs[i].Parent], false);
            t[i].localPosition = top ? defs[i].Head : defs[i].Head - defs[defs[i].Parent].Head;
        }
        weaponBone = new GameObject("Оружие").transform;
        weaponBone.SetParent(t[ArtLib.BoneIndex("Hand.R")], false);
        return t;
    }

    public Transform Bone(string name) => bones[ArtLib.BoneIndex(name)];

    public static void Apply(ArtPose p, Transform[] bones, Transform weaponBone)
    {
        bones[0].localPosition = p.Hip;
        for (int i = 0; i < bones.Length; i++) bones[i].localRotation = p.Rot[i];
        weaponBone.localPosition = p.Weapon;
        weaponBone.localRotation = p.Rot[bones.Length];
    }

    private void Build(string theme)
    {
        model = new GameObject("Модель").transform;
        model.SetParent(transform, false);
        bones = BuildBones(model, out weaponBone);
        spine = ArtLib.BoneIndex("Spine");
        chest = ArtLib.BoneIndex("Chest");
        neck = ArtLib.BoneIndex("Neck");
        head = ArtLib.BoneIndex("Head");

        Material mat = ArtLib.Soldier(theme);
        skins = new SkinnedMeshRenderer[3];
        var lods = new LOD[3];
        float[] screen = { 0.22f, 0.07f, 0.006f };
        for (int i = 0; i < 3; i++)
        {
            var go = new GameObject("LOD" + i);
            go.transform.SetParent(model, false);
            SkinnedMeshRenderer r = go.AddComponent<SkinnedMeshRenderer>();
            r.sharedMesh = ArtLib.Meshes["lod" + i];
            r.bones = bones;
            r.rootBone = bones[0];
            r.localBounds = new Bounds(Vector3.zero, Vector3.one * 2.4f);
            r.sharedMaterial = mat;
            r.quality = i == 0 ? SkinQuality.Bone4 : SkinQuality.Bone2;
            r.shadowCastingMode = i == 2 ? ShadowCastingMode.Off : ShadowCastingMode.On;
            skins[i] = r;
            lods[i] = new LOD(screen[i], new Renderer[] { r });
        }
        LODGroup g = model.gameObject.AddComponent<LODGroup>();
        g.SetLODs(lods);
        g.size = 1.9f;
        g.localReferencePoint = new Vector3(0f, 0.95f, 0f);

        weaponMesh = weaponBone.gameObject.AddComponent<MeshFilter>();
        weaponRenderer = weaponBone.gameObject.AddComponent<MeshRenderer>();
        weaponRenderer.sharedMaterial = ArtLib.Weapons();
        Muzzle = new GameObject("Дуло").transform;
        Muzzle.SetParent(weaponBone, false);

        int stride = bones.Length + 1;
        pose = new ArtPose(stride);
        tmp = new ArtPose(stride);
        up = new ArtPose(stride);
        weapon = GetComponent<Weapon>();
        controller = GetComponent<ThirdPersonController>();
        lastPos = transform.position;
        phase = Random.value;
        idleTime = Random.value * 3f;
        frameOffset = Random.Range(0, 3);
        if (weapon == null) SetWeapon("rifle");
        Tick(0f);
    }

    private void OnEnable()
    {
        Health.AnyDamage += OnDamage;
    }

    private void OnDisable()
    {
        Health.AnyDamage -= OnDamage;
    }

    public void SetWeapon(string id)
    {
        if (id == null) id = "";
        if (WeaponId == id) return;
        WeaponId = id;
        bool has = id.Length > 0 && ArtLib.Meshes.ContainsKey(id);
        weaponMesh.sharedMesh = has ? ArtLib.Meshes[id] : null;
        weaponRenderer.enabled = has && !Hidden;
        Muzzle.localPosition = WeaponArt.Muzzle(id);
    }

    /// Вид от первого лица: своё тело не рисуется, но тень остаётся
    public void SetHidden(bool hidden)
    {
        Hidden = hidden;
        for (int i = 0; i < skins.Length; i++)
            skins[i].shadowCastingMode = hidden ? ShadowCastingMode.ShadowsOnly : (i == 2 ? ShadowCastingMode.Off : ShadowCastingMode.On);
        weaponRenderer.shadowCastingMode = hidden ? ShadowCastingMode.ShadowsOnly : ShadowCastingMode.On;
    }

    /// Выстрел: отдача и поднятый ствол ещё на секунду
    public void Fire()
    {
        kick = 1f;
        aimUntil = Time.time + 1.4f;
    }

    private void OnDamage(Health victim, float damage, BodyPart part, Health attacker)
    {
        if (victim != Health || part == BodyPart.Zone) return;
        Vector3 d = attacker != null ? transform.InverseTransformDirection(attacker.transform.position - transform.position) : Vector3.forward;
        d.y = 0f;
        flinchAxis = Quaternion.AngleAxis(12f, Vector3.Cross(d.normalized, Vector3.up) + Vector3.up * 0.3f);
        flinch = 1f;
        deathBack = d.z >= 0f;
    }

    /// Падение вместо исчезновения. Тело остаётся на земле и позже убирается.
    public void Die()
    {
        if (Dead) return;
        Dead = true;
        deathT = 0f;
        foreach (Hitbox h in GetComponentsInChildren<Hitbox>()) h.GetComponent<Collider>().enabled = false;
        BotAI ai = GetComponent<BotAI>();
        if (ai != null) ai.enabled = false;
        NavMeshAgent agent = GetComponent<NavMeshAgent>();
        if (agent != null) agent.enabled = false;
        SetHidden(false);
        Sfx.At("fall", transform.position, 0.9f, 25f);
    }

    private void LateUpdate()
    {
        float dt = Time.deltaTime;
        if (dt <= 0f) return;

        Vector3 v = (transform.position - lastPos) / dt;
        lastPos = transform.position;
        if (v.sqrMagnitude > 400f) v = Vector3.zero;                 // перенос в другую точку
        velocity = Vector3.Lerp(velocity, v, 1f - Mathf.Exp(-14f * dt));

        if (weapon != null) SetWeapon(weapon.Item != null ? weapon.Item.Def.Id : "");
        if (controller != null) Crouching = controller.IsCrouching;
        Footsteps(dt);

        // Далёких и невидимых бойцов считаем реже
        bool visible = false;
        foreach (SkinnedMeshRenderer s in skins) visible |= s.isVisible;
        Camera cam = Camera.main;
        float dist = cam != null ? (cam.transform.position - transform.position).magnitude : 0f;
        int every = Dead ? 1 : !visible ? 6 : dist > 70f ? 3 : dist > 35f ? 2 : 1;
        pendingDt += dt;
        if (every > 1 && (Time.frameCount + frameOffset) % every != 0) return;
        Tick(pendingDt);
        pendingDt = 0f;
    }

    private float pendingDt;

    /// Один шаг анимации. Открыт для снимков в редакторе (там нет кадров игры).
    public void Tick(float dt)
    {
        if (Dead)
        {
            deathT += dt;
            ArtClip d = ArtLib.Clips[deathBack ? "death_back" : "death_front"];
            d.Sample(deathT / d.Length, tmp);
            pose.Blend(tmp, dt <= 0f ? 1f : Mathf.Clamp01(deathT / 0.15f));
            Apply(pose, bones, weaponBone);
            // Тела ботов через время уходят под землю и выключаются; своё остаётся в кадре финала
            if (controller == null && deathT > 14f)
            {
                model.localPosition = Vector3.down * (deathT - 14f) * 0.25f;
                if (deathT > 18f) gameObject.SetActive(false);
            }
            return;
        }

        bool pistol = WeaponId == "pistol";
        Vector3 local = transform.InverseTransformDirection(velocity);
        local.y = 0f;
        float speed = local.magnitude;
        bool air = Mathf.Abs(velocity.y) > 1.6f;

        crouchW = Mathf.MoveTowards(crouchW, Crouching ? 1f : 0f, dt * 6f);
        airW = Mathf.MoveTowards(airW, air ? 1f : 0f, dt * 7f);
        bool aim = Aiming || Time.time < aimUntil;
        aimW = Mathf.MoveTowards(aimW, aim ? 1f : 0f, dt * 6f);
        kick = Mathf.Max(0f, kick - dt * 9f);
        flinch = Mathf.Max(0f, flinch - dt * 4.5f);

        idleTime += dt;
        ArtLib.Clips["idle"].Sample(idleTime / 3f, pose);
        float move = Mathf.Clamp01((speed - 0.1f) / 0.9f);
        float jog = Mathf.Clamp01((speed - 1.7f) / 1.4f);

        if (move > 0f || crouchW > 0f)
        {
            Vector3 n = speed > 0.01f ? local / speed : Vector3.forward;
            float side = n.x * n.x;
            float stride = Mathf.Lerp(Mathf.Lerp(1.35f, 2.5f, jog), 1.13f, crouchW) * (1f - 0.32f * side) * (n.z < 0f ? 0.8f : 1f);
            phase = Mathf.Repeat(phase + dt * Mathf.Min(speed / stride, 2.6f), 1f);

            if (crouchW < 1f)
            {
                if (jog < 1f) BlendDirs("walk", n, move * (1f - jog) / Mathf.Max(0.001f, 1f - move * jog));
                if (jog > 0f) BlendDirs("jog", n, move * jog);
            }
            if (crouchW > 0f)
            {
                up.Copy(pose);
                ArtLib.Clips["crouch_idle"].Sample(idleTime / 3f, pose);
                if (move > 0f) BlendDirs("crouch", n, move);
                up.Blend(pose, crouchW);
                pose.Copy(up);
            }
        }
        if (airW > 0f)
        {
            ArtLib.Clips["air"].Sample(0f, tmp);
            pose.Blend(tmp, airW * 0.85f);
        }

        // Руки: стойка по виду оружия, прицеливание, перезарядка
        if (pistol)
        {
            ArtLib.Clips["up_pistol_ready"].Sample(idleTime / 3f, tmp);
            pose.BlendArms(tmp, 1f, ArtLib.ArmMask);
        }
        ArtLib.Clips[pistol ? "up_pistol" : "up_aim"].Sample(idleTime / 3f, up);
        pose.BlendArms(up, aimW, ArtLib.ArmMask);
        UpdateReload(dt, pistol);

        AimSpine();
        Apply(pose, bones, weaponBone);
    }

    private void BlendDirs(string set, Vector3 n, float w)
    {
        // Направления складываются по очереди так, чтобы итоговые доли были n.x² и n.z²
        float z = n.z * n.z, x = n.x * n.x;
        ArtLib.Clips[set + (n.z >= 0f ? "_f" : "_b")].Sample(phase, tmp);
        dirPose ??= new ArtPose(bones.Length + 1);
        dirPose.Copy(tmp);
        if (x > 0.02f)
        {
            ArtLib.Clips[set + (n.x >= 0f ? "_r" : "_l")].Sample(phase, tmp);
            dirPose.Blend(tmp, x / (x + z));
        }
        pose.Blend(dirPose, w);
    }

    private ArtPose dirPose;

    private void UpdateReload(float dt, bool pistol)
    {
        bool now = weapon != null && weapon.IsReloading;
        if (now && !reloading)
        {
            reloadT = 0f;
            reloadLength = weapon.Stats != null ? weapon.Stats.ReloadTime : 2f;
        }
        reloading = now;
        reloadW = Mathf.MoveTowards(reloadW, now ? 1f : 0f, dt * 7f);
        if (reloadW <= 0f) return;
        reloadT += dt;
        ArtLib.Clips[pistol ? "reload_pistol" : "reload_rifle"].Sample(reloadT / reloadLength, tmp);
        pose.BlendArms(tmp, reloadW, ArtLib.ArmMask);
    }

    /// Корпус и голова следуют за взглядом; отдача и попадания качают грудь
    private void AimSpine()
    {
        Quaternion look = Quaternion.AngleAxis(Mathf.Clamp(Pitch, -60f, 60f), Vector3.right);
        Quaternion hips = pose.Rot[0];
        Quaternion spineM = hips * pose.Rot[spine];
        Quaternion chestM = spineM * pose.Rot[chest];

        Quaternion aimSpine = up.Rot[0] * up.Rot[spine];
        Quaternion aimChest = aimSpine * up.Rot[chest];
        float w = aimW * (1f - reloadW * 0.7f);
        spineM = Quaternion.Slerp(spineM, Quaternion.Slerp(Quaternion.identity, look, 0.45f) * Quaternion.Slerp(spineM, aimSpine, 0.6f), w);
        chestM = Quaternion.Slerp(chestM, look * aimChest, w);

        if (kick > 0f) chestM = Quaternion.AngleAxis(-3.2f * kick, Vector3.right) * chestM;
        if (flinch > 0f)
        {
            Quaternion f = Quaternion.Slerp(Quaternion.identity, flinchAxis, flinch * flinch);
            spineM = Quaternion.Slerp(Quaternion.identity, f, 0.5f) * spineM;
            chestM = f * chestM;
        }

        Quaternion headM = Quaternion.Slerp(Quaternion.identity, look, 0.75f) * Quaternion.AngleAxis(aimW * 5f, Vector3.forward);
        Quaternion neckM = Quaternion.Slerp(chestM, headM, 0.55f);
        pose.Rot[spine] = Quaternion.Inverse(hips) * spineM;
        pose.Rot[chest] = Quaternion.Inverse(spineM) * chestM;
        pose.Rot[neck] = Quaternion.Inverse(chestM) * neckM;
        pose.Rot[head] = Quaternion.Inverse(neckM) * headM;
        pose.Weapon += pose.Rot[bones.Length] * new Vector3(0f, 0f, -0.03f * kick);
    }

    private void Footsteps(float dt)
    {
        if (Dead) return;
        float speed = new Vector2(velocity.x, velocity.z).magnitude;
        if (speed < 1f || Mathf.Abs(velocity.y) > 1.6f) { stepAcc = 0.6f; return; }
        stepAcc += speed * dt / (speed > 3f ? 1.25f : 0.8f);
        if (stepAcc < 1f) return;
        stepAcc -= 1f;
        bool mine = controller != null;
        Sfx.At("step" + Random.Range(1, 5), transform.position, (mine ? 0.28f : 0.55f) * (Crouching ? 0.35f : 1f), 22f);
    }
}

/// Точки на моделях оружия (задаёт tools/art/weapons.py)
public static class WeaponArt
{
    public static Vector3 Muzzle(string id) => id switch
    {
        "pistol" => new Vector3(0f, 0.056f, 0.152f),
        "shotgun" => new Vector3(0f, 0.080f, 0.624f),
        "sniper" => new Vector3(0f, 0.088f, 0.884f),
        _ => new Vector3(0f, 0.056f, 0.628f),
    };

    public static Vector3 Eject(string id) => id switch
    {
        "pistol" => new Vector3(0.015f, 0.062f, 0.045f),
        "shotgun" => new Vector3(0.022f, 0.070f, 0.110f),
        "sniper" => new Vector3(0.024f, 0.090f, 0.060f),
        _ => new Vector3(0.020f, 0.092f, 0.090f),
    };

    /// Высота прицельной линии над рукояткой
    public static float Sight(string id) => id switch { "pistol" => 0.079f, "shotgun" => 0.114f, "sniper" => 0.150f, _ => 0.124f };

    /// Отдача: подъём ствола в градусах за выстрел
    public static float Recoil(string id) => id switch { "pistol" => 0.9f, "shotgun" => 3.2f, "sniper" => 3.6f, _ => 0.55f };
}
