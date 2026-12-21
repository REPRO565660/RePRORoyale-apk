using UnityEngine;

/// Игрок: движение от третьего лица, прыжок, присед, прицеливание. Управляется TouchInput.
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

    private CharacterController cc;
    private float verticalVelocity;
    private bool jumpRequested;

    private void Awake()
    {
        cc = GetComponent<CharacterController>();
        Health = GetComponent<Health>();
    }

    private void Update()
    {
        if (!IsAlive || (MatchManager.Instance != null && MatchManager.Instance.Finished)) return;
        TouchInput input = TouchInput.Instance;
        if (input == null) return;
        float dt = Time.deltaTime;

        // Тело поворачивается по обзору; камера следует за его направлением
        transform.Rotate(0f, input.LookDelta.x * GameSettings.Sensitivity * 0.12f, 0f);

        if (cc.isGrounded)
        {
            verticalVelocity = -2f;
            if (jumpRequested && !IsCrouching) verticalVelocity = jumpForce;
        }
        jumpRequested = false;
        verticalVelocity += gravity * dt;

        float speed = IsCrouching ? crouchSpeed : walkSpeed;
        if (IsAiming) speed *= aimSpeedFactor;

        Vector3 move = (transform.right * input.Move.x + transform.forward * input.Move.y) * speed;
        move.y = verticalVelocity;
        cc.Move(move * dt);
    }

    public void RequestJump() => jumpRequested = true;

    public void ToggleCrouch()
    {
        IsCrouching = !IsCrouching;
        cc.height = IsCrouching ? 1.1f : 1.8f;
        cc.center = new Vector3(0f, cc.height / 2f, 0f);
    }

    /// Прицеливание: камера переходит к глазам, тело скрывается (вид от первого лица)
    public void ToggleAim()
    {
        IsAiming = !IsAiming;
        foreach (Renderer r in GetComponentsInChildren<Renderer>(true))
            r.enabled = !IsAiming;
    }
}
