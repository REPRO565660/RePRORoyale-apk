using UnityEngine;

/// Камера игрока. Основной режим — от первого лица, с руками и оружием; кнопкой включается вид из-за плеча.
/// Прицеливание приближает картинку. На время заставки и итогов камерой управляет Cinematics.
public class ThirdPersonCamera : MonoBehaviour
{
    [SerializeField] private float distance = 2.6f;
    [SerializeField] private float shoulderOffset = 0.55f;
    [SerializeField] private float minPitch = -80f;
    [SerializeField] private float maxPitch = 80f;
    [SerializeField] private LayerMask blockers = ~0;

    public Camera Cam { get; private set; }
    public Transform Target { get; set; }
    public ThirdPersonController Controller { get; set; }
    public bool FirstPerson { get; private set; }
    public bool Cinematic { get; set; }
    public ViewModel View { get; private set; }
    public float Pitch => pitch;

    private float pitch;
    private float recoil, recoilTarget, recoilYaw;
    private float eye = 1.62f;
    private float shake;
    private Vector3 lastTarget;
    private Vector3 velocity;
    private bool wasGrounded = true;
    private SoldierModel body;

    private void Awake()
    {
        Cam = GetComponent<Camera>();
        FirstPerson = GameSettings.FirstPerson;
    }

    /// Выбранный вид запоминается на следующие матчи
    public void ToggleView() => GameSettings.FirstPerson = FirstPerson = !FirstPerson;

    /// Точка глаз игрока и направление взгляда без тряски
    public Vector3 EyePosition => Target != null ? Target.position + Vector3.up * eye : transform.position;

    public Quaternion LookRotation => Quaternion.Euler(pitch - recoil, Target != null ? Target.eulerAngles.y : 0f, 0f);

    /// Отдача: ствол уводит вверх и немного вбок, потом плавно возвращается
    public void AddRecoil(string weapon)
    {
        float k = WeaponArt.Recoil(weapon) * (Controller != null && Controller.IsAiming ? 0.6f : 1f) * (Controller != null && Controller.IsCrouching ? 0.75f : 1f);
        recoilTarget = Mathf.Min(recoilTarget + k, 9f);
        recoilYaw += Random.Range(-0.35f, 0.35f) * k;
        shake = Mathf.Min(1f, shake + k * 0.12f);
        if (View != null) View.Kick(weapon);
    }

    public void Shake(float amount) => shake = Mathf.Min(1.5f, shake + amount);

    private void LateUpdate()
    {
        if (Target == null || Cam == null) return;
        if (body == null)
        {
            body = Target.GetComponent<SoldierModel>();
            lastTarget = Target.position;
        }
        if (View == null) View = ViewModel.Create(Cam);
        if (Cinematic)
        {
            View.Show(false);
            if (body != null && body.Hidden) body.SetHidden(false);
            return;
        }

        float dt = Time.deltaTime;
        bool aiming = Controller != null && Controller.IsAiming;
        bool crouch = Controller != null && Controller.IsCrouching;
        Weapon weapon = Target.GetComponent<Weapon>();
        string id = weapon != null && weapon.Item != null ? weapon.Item.Def.Id : "";
        bool scoped = aiming && FirstPerson && id == "sniper";

        Vector2 look = TouchInput.Instance != null ? TouchInput.Instance.LookDelta : Vector2.zero;
        float zoom = Cam.fieldOfView / 70f * (aiming ? GameSettings.AimSensitivity : 1f);
        pitch = Mathf.Clamp(pitch - look.y * GameSettings.Sensitivity * 0.12f * zoom, minPitch, maxPitch);
        recoilTarget = Mathf.MoveTowards(recoilTarget, 0f, dt * (4f + recoilTarget * 5f));
        recoil = Mathf.Lerp(recoil, recoilTarget, 1f - Mathf.Exp(-28f * dt));
        if (Mathf.Abs(recoilYaw) > 0.001f)
        {
            float y = recoilYaw * Mathf.Min(1f, dt * 14f);
            Target.Rotate(0f, y, 0f);
            recoilYaw -= y;
        }
        shake = Mathf.MoveTowards(shake, 0f, dt * 3.5f);
        eye = Mathf.Lerp(eye, crouch ? 1.08f : 1.62f, 1f - Mathf.Exp(-12f * dt));

        if (dt > 0f) velocity = Vector3.Lerp(velocity, (Target.position - lastTarget) / dt, 1f - Mathf.Exp(-16f * dt));
        lastTarget = Target.position;
        bool grounded = Controller == null || Controller.IsGrounded;
        if (grounded && !wasGrounded) View.Land();
        wasGrounded = grounded;

        float t = Time.time * 27f;
        Quaternion tremor = Quaternion.Euler((Mathf.PerlinNoise(t, 0f) - 0.5f) * shake * 2.2f, (Mathf.PerlinNoise(0f, t) - 0.5f) * shake * 2.2f, (Mathf.PerlinNoise(t, t) - 0.5f) * shake * 3f);
        Quaternion rot = LookRotation;

        if (FirstPerson)
        {
            transform.SetPositionAndRotation(EyePosition, rot * tremor);
        }
        else
        {
            Vector3 pivot = Target.position + Vector3.up * (eye - 0.05f);
            Vector3 offset = rot * new Vector3(shoulderOffset, 0.12f, -(aiming ? distance * 0.55f : distance));
            float len = offset.magnitude;
            Vector3 dir = offset / len;
            float clip = len;
            foreach (RaycastHit h in Physics.SphereCastAll(pivot, 0.2f, dir, len, blockers, QueryTriggerInteraction.Ignore))
            {
                if (h.collider.GetComponentInParent<Health>() != null) continue;
                clip = Mathf.Min(clip, h.distance);
            }
            transform.SetPositionAndRotation(pivot + dir * Mathf.Max(0.05f, clip), rot * tremor);
        }

        float fov = !aiming ? 70f : scoped ? 14f : FirstPerson ? 48f : 52f;
        Cam.fieldOfView = Mathf.Lerp(Cam.fieldOfView, fov, 1f - Mathf.Exp(-14f * dt));

        if (body != null)
        {
            body.Pitch = pitch - recoil;
            body.Aiming = aiming;
            if (body.Hidden != FirstPerson) body.SetHidden(FirstPerson);
        }
        bool showArms = FirstPerson && !(scoped && Cam.fieldOfView < 30f);
        View.Show(showArms);
        if (showArms) View.Tick(dt, weapon, aiming, Target.InverseTransformDirection(velocity), grounded, look * GameSettings.Sensitivity);
        CombatHud.SetScope(scoped && Cam.fieldOfView < 30f);
    }
}
