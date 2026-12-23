using UnityEngine;

/// Игрок: движение с разгоном и торможением, прыжок, присед, прицеливание. Управляется TouchInput.
[RequireComponent(typeof(CharacterController))]
public class ThirdPersonController : MonoBehaviour
{
    [SerializeField] private float walkSpeed = 5f;
    [SerializeField] private float crouchSpeed = 2.5f;
    [SerializeField] private float aimSpeedFactor = 0.6f;
    [SerializeField] private float jumpForce = 6f;
    [SerializeField] private float gravity = -20f;

    public Health Health { get; private set; }
    public bool IsAlive => Health != null && !Health.IsDead;
    public bool IsCrouching { get; private set; }
    public bool IsAiming { get; private set; }
    public bool IsGrounded => cc == null || cc.isGrounded || !cc.enabled;

    private CharacterController cc;
    private float verticalVelocity;
    private bool jumpRequested;
    private Vector3 planar;
    private ThirdPersonCamera view;

    private void Awake()
    {
        cc = GetComponent<CharacterController>();
        Health = GetComponent<Health>();
    }

    private void Update()
    {
        if (!IsAlive || (MatchManager.Instance != null && (MatchManager.Instance.Finished || MatchManager.Instance.Intro))) return;
        TouchInput input = TouchInput.Instance;
        if (input == null) return;
        float dt = Time.deltaTime;

        // Тело поворачивается по обзору; камера следует за его направлением
        // (в прицеле обзор медленнее, чтобы наводиться точнее)
        if (view == null) view = FindObjectOfType<ThirdPersonCamera>();
        float zoom = view != null && view.Cam != null ? view.Cam.fieldOfView / 70f : 1f;
        if (IsAiming) zoom *= GameSettings.AimSensitivity;
        transform.Rotate(0f, input.LookDelta.x * GameSettings.Sensitivity * 0.12f * zoom, 0f);

        if (cc.isGrounded)
        {
            verticalVelocity = -2f;
            if (jumpRequested && !IsCrouching) verticalVelocity = jumpForce;
        }
        jumpRequested = false;
        verticalVelocity += gravity * dt;

        float speed = IsCrouching ? crouchSpeed : walkSpeed;
        if (IsAiming) speed *= aimSpeedFactor;

        Vector3 wish = (transform.right * input.Move.x + transform.forward * input.Move.y) * speed;
        planar = Vector3.MoveTowards(planar, wish, dt * (cc.isGrounded ? 38f : 9f));
        Vector3 move = planar;
        move.y = verticalVelocity;
        cc.Move(move * dt);
    }

    public void RequestJump() => jumpRequested = true;

    public void ToggleCrouch()
    {
        IsCrouching = !IsCrouching;
        cc.height = IsCrouching ? 1.1f : 1.8f;
        cc.center = new Vector3(0f, cc.height / 2f, 0f);
        Health.AimHeight = IsCrouching ? 0.8f : 1.2f;
    }

    /// Прицеливание: картинку приближает камера (ThirdPersonCamera)
    public void ToggleAim() => IsAiming = !IsAiming;
}
