using UnityEngine;
using UnityEngine.EventSystems;

/// Сенсорный ввод. Левая половина экрана — джойстик движения, правая — обзор.
/// Кнопки вызывают публичные методы этого компонента (OnClick или EventTrigger).
/// В Player Settings: Active Input Handling = Input Manager (Old) или Both.
public class TouchInput : MonoBehaviour
{
    public static TouchInput Instance { get; private set; }

    [SerializeField] private float joystickRadius = 120f;   // до полного отклонения, в точках экрана высотой 1080

    public Vector2 Move { get; private set; }
    public Vector2 LookDelta { get; private set; }
    public bool FireHeld => touchFire || padFire;
    public bool MoveActive => moveFinger >= 0;
    public Vector2 MoveOrigin => moveOrigin;
    public ThirdPersonController Player { get; set; }

#if UNITY_STANDALONE || UNITY_EDITOR
    // Проверка на компьютере: клавиши WASD и мышь с зажатой правой кнопкой; Probe задаёт Sim-поля сам
    [System.NonSerialized] public Vector2 SimMove, SimLook;
    [System.NonSerialized] public bool SimFire;

    private void ReadDesktop()
    {
        Move = Vector2.ClampMagnitude(SimMove + new Vector2(Input.GetAxisRaw("Horizontal"), Input.GetAxisRaw("Vertical")), 1f);
        LookDelta = SimLook;
        if (Input.GetMouseButton(1)) LookDelta += new Vector2(Input.GetAxis("Mouse X"), Input.GetAxis("Mouse Y")) * 12f;
        touchFire = SimFire || Input.GetKey(KeyCode.LeftControl);
    }
#endif

    private bool touchFire, padFire;
    private bool padAim;                 // прицел включён геймпадом: отпустили курок — выключаем
    private float menuHeld;
    private InventoryPanel bag;

    private int moveFinger = -1;
    private int lookFinger = -1;
    private Vector2 moveOrigin;

    private void Awake() => Instance = this;

    private void OnDestroy()
    {
        if (Instance == this) Instance = null;
    }

    private void Update()
    {
        Move = Vector2.zero;
        LookDelta = Vector2.zero;
#if UNITY_STANDALONE || UNITY_EDITOR
        if (!Input.touchSupported || SimFire || SimMove != Vector2.zero) ReadDesktop();
#endif
        float half = Screen.width * 0.5f;
        float unit = 1080f / Mathf.Max(1, Screen.height);     // на всех экранах одинаковая чувствительность

        foreach (Touch t in Input.touches)
        {
            switch (t.phase)
            {
                case TouchPhase.Began:
                    // Касания по кнопкам UI обрабатывает сама кнопка
                    if (EventSystem.current != null && EventSystem.current.IsPointerOverGameObject(t.fingerId)) break;
                    if (t.position.x < half && moveFinger < 0)
                    {
                        moveFinger = t.fingerId;
                        moveOrigin = t.position;
                    }
                    else if (t.position.x >= half && lookFinger < 0)
                    {
                        lookFinger = t.fingerId;
                    }
                    break;

                case TouchPhase.Moved:
                case TouchPhase.Stationary:
                    // Палец на кнопке огня тоже водит прицелом: можно стрелять и целиться одним пальцем
                    if (touchFire && lookFinger < 0 && t.fingerId != moveFinger && t.position.x >= half) lookFinger = t.fingerId;
                    if (t.fingerId == moveFinger)
                        Move = Vector2.ClampMagnitude((t.position - moveOrigin) * unit / joystickRadius, 1f);
                    else if (t.fingerId == lookFinger)
                        LookDelta += t.deltaPosition * unit;
                    break;

                case TouchPhase.Ended:
                case TouchPhase.Canceled:
                    if (t.fingerId == moveFinger) moveFinger = -1;
                    if (t.fingerId == lookFinger) lookFinger = -1;
                    break;
            }
        }
        ReadPad();
    }

    // ---- Геймпад ----

    /// Скорость обзора стиком до упора, градусов в секунду. LookDelta меряется в пикселях: 0.12 градуса на пиксель
    private const float PadLookSpeed = 210f;

    private void ReadPad()
    {
        PadInput.Poll();
        if (bag == null) bag = FindObjectOfType<InventoryPanel>();
        bool window = bag != null && bag.IsOpen;
        padFire = !window && PadInput.Held(PadAction.Fire);
        if (Player == null) return;

        if (PadInput.Down(PadAction.Bag) && bag != null) bag.TogglePanel();
        menuHeld = PadInput.Held(PadAction.Menu) ? menuHeld + Time.unscaledDeltaTime : 0f;
        if (menuHeld > 1f)
        {
            menuHeld = 0f;
            FindObjectOfType<Hud>()?.BackToMenu();
            return;
        }

        Vector2 move = PadInput.Move();
        if (move != Vector2.zero && !window) Move = move;
        if (window) return;

        Vector2 look = PadInput.Look();
        if (look != Vector2.zero)
            LookDelta += look * (PadLookSpeed * PadInput.Speed / GameSettings.Sensitivity * OnTarget() * Time.deltaTime / 0.12f);

        bool aim = PadInput.Held(PadAction.Aim);
        if (aim != padAim)
        {
            padAim = aim;
            if (Player.IsAiming != aim) Player.ToggleAim();
        }
        if (PadInput.Down(PadAction.Jump)) OnJumpButton();
        if (PadInput.Down(PadAction.Crouch)) OnCrouchButton();
        if (PadInput.Down(PadAction.Reload)) OnReloadButton();
        if (PadInput.Down(PadAction.Swap)) OnSwitchWeaponButton();
        if (PadInput.Down(PadAction.Pickup)) OnPickupButton();
        if (PadInput.Down(PadAction.View)) OnViewButton();
        if (PadInput.Down(PadAction.Heal)) Player.GetComponent<Inventory>()?.UseFirstHeal();
    }

    /// Прицел на враге: обзор стиком чуть вязче, как в консольных боевиках
    private static float OnTarget()
    {
        Camera cam = Camera.main;
        if (cam == null) return 1f;
        Ray ray = new Ray(cam.transform.position + cam.transform.forward * 0.8f, cam.transform.forward);
        return Physics.SphereCast(ray, 0.25f, out RaycastHit hit, 90f) && hit.collider.TryGetComponent(out Hitbox _) ? 0.55f : 1f;
    }

    // ---- Кнопки ----

    public void OnFireDown() => touchFire = true;
    public void OnFireUp() => touchFire = false;
    public void OnJumpButton() => Player?.RequestJump();
    public void OnCrouchButton() => Player?.ToggleCrouch();
    public void OnAimButton() => Player?.ToggleAim();
    public void OnViewButton()
    {
        ThirdPersonCamera c = FindObjectOfType<ThirdPersonCamera>();
        if (c != null) c.ToggleView();
    }
    public void OnReloadButton() => Player?.GetComponent<PlayerShooter>()?.Reload();
    public void OnPickupButton() => Player?.GetComponent<Inventory>()?.PickupInSight();
    public void OnSwitchWeaponButton() => Player?.GetComponent<Inventory>()?.SwitchWeapon();
}
