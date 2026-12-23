using UnityEngine;
using UnityEngine.Rendering;

/// Руки и оружие от первого лица. Модель стоит в пространстве камеры и уменьшена к ней,
/// поэтому ствол не проходит сквозь стены, а на экране размер не меняется.
public class ViewModel : MonoBehaviour
{
    private const float Shrink = 0.32f;
    private const float ModelFov = 56f;

    public Transform Muzzle { get; private set; }
    public float Scale => Shrink;

    private Camera cam;
    private Transform space;
    private Transform rig;
    private Transform[] bones;
    private Transform weaponBone;
    private MeshFilter weaponMesh;
    private Renderer[] renderers;
    private ArtPose pose, tmp;
    private string weaponId = "";
    private float aim, draw = 1f, bobT, bobW, reloadW, reloadT, kickPos, kickVel, kickRot, kickRotVel, land;
    private bool reloading;
    private Vector2 sway;
    private int chest;

    public static ViewModel Create(Camera cam)
    {
        ArtLib.Load();
        ViewModel v = cam.gameObject.AddComponent<ViewModel>();
        v.cam = cam;
        v.space = new GameObject("Вид от первого лица").transform;
        v.space.SetParent(cam.transform, false);
        v.rig = new GameObject("Руки").transform;
        v.rig.SetParent(v.space, false);
        v.bones = SoldierModel.BuildBones(v.rig, out v.weaponBone);
        v.chest = ArtLib.BoneIndex("Chest");

        SkinnedMeshRenderer arms = v.rig.gameObject.AddComponent<SkinnedMeshRenderer>();
        arms.sharedMesh = ArtLib.Meshes["arms"];
        arms.bones = v.bones;
        arms.rootBone = v.bones[0];
        arms.localBounds = new Bounds(Vector3.zero, Vector3.one * 8f);
        arms.quality = SkinQuality.Bone4;
        arms.updateWhenOffscreen = true;
        arms.sharedMaterial = ArtLib.Soldier("green");

        v.weaponMesh = v.weaponBone.gameObject.AddComponent<MeshFilter>();
        MeshRenderer wr = v.weaponBone.gameObject.AddComponent<MeshRenderer>();
        wr.sharedMaterial = ArtLib.Weapons();
        v.renderers = new Renderer[] { arms, wr };
        foreach (Renderer r in v.renderers)
        {
            r.shadowCastingMode = ShadowCastingMode.Off;
            r.receiveShadows = false;
        }
        v.Muzzle = new GameObject("Дуло").transform;
        v.Muzzle.SetParent(v.weaponBone, false);
        v.pose = new ArtPose(v.bones.Length + 1);
        v.tmp = new ArtPose(v.bones.Length + 1);
        return v;
    }

    public void Show(bool on)
    {
        if (space.gameObject.activeSelf != on) space.gameObject.SetActive(on);
    }

    public void Kick(string weapon)
    {
        float k = weapon == "shotgun" || weapon == "sniper" ? 1.9f : weapon == "pistol" ? 1.1f : 0.75f;
        kickVel -= 1.15f * k;
        kickRotVel -= 95f * k;
    }

    public void Land() => land = 1f;

    /// Оружие рядом с камерой и видно (для самопроверки игры)
    public bool InPlace => space.gameObject.activeInHierarchy && weaponMesh.sharedMesh != null
        && (weaponBone.position - cam.transform.position).sqrMagnitude < 1f;

    /// Гильза из окна выброса
    public void EjectShell()
    {
        Vector3 p = weaponBone.TransformPoint(WeaponArt.Eject(weaponId));
        CombatFx.Get().Shell(p, (cam.transform.right * 2.2f + cam.transform.up * 1.4f + Random.insideUnitSphere * 0.4f) * Shrink, Shrink);
    }

    /// Вызывает камера после того, как встала на место.
    public void Tick(float dt, Weapon weapon, bool aiming, Vector3 localVelocity, bool grounded, Vector2 look)
    {
        string id = weapon != null && weapon.Item != null ? weapon.Item.Def.Id : "";
        if (id != weaponId)
        {
            weaponId = id;
            weaponMesh.sharedMesh = id.Length > 0 && ArtLib.Meshes.ContainsKey(id) ? ArtLib.Meshes[id] : null;
            Muzzle.localPosition = WeaponArt.Muzzle(id);
            draw = 0f;
            if (id.Length > 0 && dt > 0f) Sfx.Ui("draw", 0.45f);
        }
        bool any = weaponId.Length > 0;
        foreach (Renderer r in renderers) r.enabled = any;
        if (!any) return;
        bool pistol = weaponId == "pistol";

        // Поза рук: прицеливание — основа, перезарядка — поверх
        ArtClip hold = ArtLib.Clips[pistol ? "up_pistol" : "up_aim"];
        hold.Sample(0f, pose);
        Matrix4x4 refWeapon = WeaponMatrix(pose);

        bool now = weapon.IsReloading;
        if (now && !reloading)
        {
            reloadT = 0f;
            if (dt > 0f) Sfx.Ui("reload", 0.7f);
        }
        reloading = now;
        reloadW = Mathf.MoveTowards(reloadW, now ? 1f : 0f, dt * 5f);
        if (reloadW > 0f)
        {
            float len = weapon.Stats != null ? weapon.Stats.ReloadTime : 2f;
            reloadT += dt / len;
            ArtLib.Clips[pistol ? "reload_pistol" : "reload_rifle"].Sample(Mathf.Lerp(0.06f, 0.94f, reloadT), tmp);
            pose.Blend(tmp, Mathf.SmoothStep(0f, 1f, reloadW));
        }
        SoldierModel.Apply(pose, bones, weaponBone);

        aim = Mathf.MoveTowards(aim, aiming && reloadW < 0.3f ? 1f : 0f, dt * 6f);
        float a = Mathf.SmoothStep(0f, 1f, aim);
        draw = Mathf.MoveTowards(draw, 1f, dt * 2.8f);

        // Покачивание при ходьбе, запаздывание за взглядом, пружина отдачи
        float speed = new Vector2(localVelocity.x, localVelocity.z).magnitude;
        bobW = Mathf.MoveTowards(bobW, grounded ? Mathf.Clamp01(speed / 5f) : 0f, dt * 5f);
        bobT += dt * (4.5f + speed * 1.25f);
        sway = Vector2.Lerp(sway, Vector2.ClampMagnitude(look * 0.10f, 4f), 1f - Mathf.Exp(-10f * dt));
        // Шаг не больше 1/90 с: при 15 кадрах в секунду и меньше пружина разлеталась и оружие пропадало с экрана
        int steps = Mathf.Clamp(Mathf.CeilToInt(dt * 90f), 1, 45);
        float step = dt / steps;
        for (int i = 0; i < steps; i++)
        {
            kickVel += (-kickPos * 260f - kickVel * 22f) * step;
            kickPos += kickVel * step;
            kickRotVel += (-kickRot * 240f - kickRotVel * 20f) * step;
            kickRot += kickRotVel * step;
        }
        kickPos = Mathf.Clamp(kickPos, -0.12f, 0.05f);
        kickRot = Mathf.Clamp(kickRot, -14f, 6f);
        land = Mathf.MoveTowards(land, 0f, dt * 4f);

        Vector3 hip = pistol ? new Vector3(0.085f, -0.165f, 0.43f) : new Vector3(0.115f, -0.185f, 0.30f);
        float back = weaponId == "sniper" ? 0.20f : pistol ? 0.42f : 0.17f;
        Vector3 ads = new Vector3(0f, -WeaponArt.Sight(weaponId) - (pistol ? 0.002f : 0.004f), back);
        Vector3 p = Vector3.Lerp(hip, ads, a);
        float loose = Mathf.Lerp(1f, 0.12f, a);
        p.x += Mathf.Sin(bobT) * 0.010f * bobW * loose - sway.x * 0.0022f * loose - localVelocity.x * 0.0022f * loose;
        p.y += -Mathf.Abs(Mathf.Cos(bobT)) * 0.011f * bobW * loose + Mathf.Sin(Time.time * 1.6f) * 0.0018f * loose - sway.y * 0.0016f * loose - land * 0.035f;
        p.z += kickPos;
        float d = 1f - Mathf.SmoothStep(0f, 1f, draw);
        p.y -= d * 0.28f;

        Quaternion q = Quaternion.Euler(kickRot * Mathf.Lerp(1f, 0.35f, a) + d * 38f + sway.y * 0.5f * loose + reloadW * -4f,
            Mathf.Lerp(-1.6f, 0f, a) - sway.x * 0.55f * loose, Mathf.Lerp(-1.5f, 0f, a) - sway.x * 0.7f * loose - localVelocity.x * 0.5f * loose);

        // Скелет ставится так, чтобы оружие в позе прицеливания попало в нужную точку экрана
        p.y += reloadW * 0.07f;
        Matrix4x4 m = Matrix4x4.TRS(p, q, Vector3.one) * refWeapon.inverse;
        rig.localPosition = m.GetColumn(3);
        rig.localRotation = m.rotation;
        float k = Mathf.Tan(cam.fieldOfView * 0.5f * Mathf.Deg2Rad) / Mathf.Tan(Mathf.Lerp(ModelFov, Mathf.Min(ModelFov, cam.fieldOfView), a) * 0.5f * Mathf.Deg2Rad);
        space.localScale = new Vector3(k * Shrink, k * Shrink, Shrink);
    }

    /// Положение оружия в пространстве модели
    private Matrix4x4 WeaponMatrix(ArtPose p)
    {
        ArtBone[] b = ArtLib.Bones;
        int i = ArtLib.BoneIndex("Hand.R");
        Matrix4x4 m = Matrix4x4.TRS(p.Weapon, p.Rot[b.Length], Vector3.one);
        while (i >= 0)
        {
            int parent = b[i].Parent;
            Vector3 pos = parent < 0 ? p.Hip : b[i].Head - b[parent].Head;
            m = Matrix4x4.TRS(pos, p.Rot[i], Vector3.one) * m;
            i = parent;
        }
        return m;
    }
}
