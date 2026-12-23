using UnityEngine;
using UnityEngine.EventSystems;

/// Сенсорный ввод. Левая половина экрана — джойстик движения, правая — обзор.
/// Кнопки вызывают публичные методы этого компонента (OnClick или EventTrigger).
/// В Player Settings: Active Input Handling = Input Manager (Old) или Both.
public class TouchInput : MonoBehaviour
{
    public static TouchInput Instance { get; private set; }

    [SerializeField] private float joystickRadius = 90f;   // пикселей до полного отклонения

    public Vector2 Move { get; private set; }
    public Vector2 LookDelta { get; private set; }
    public bool FireHeld { get; private set; }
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
        FireHeld = SimFire || Input.GetKey(KeyCode.LeftControl);
    }
#endif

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
                    if (FireHeld && lookFinger < 0 && t.fingerId != moveFinger && t.position.x >= half) lookFinger = t.fingerId;
                    if (t.fingerId == moveFinger)
                        Move = Vector2.ClampMagnitude((t.position - moveOrigin) / joystickRadius, 1f);
                    else if (t.fingerId == lookFinger)
                        LookDelta += t.deltaPosition;
                    break;

                case TouchPhase.Ended:
                case TouchPhase.Canceled:
                    if (t.fingerId == moveFinger) moveFinger = -1;
                    if (t.fingerId == lookFinger) lookFinger = -1;
                    break;
            }
        }
    }

    // ---- Кнопки ----

    public void OnFireDown() => FireHeld = true;
    public void OnFireUp() => FireHeld = false;
    public void OnJumpButton() => Player?.RequestJump();
    public void OnCrouchButton() => Player?.ToggleCrouch();
    public void OnAimButton() => Player?.ToggleAim();
    public void OnViewButton()
    {
        ThirdPersonCamera c = FindObjectOfType<ThirdPersonCamera>();
        if (c != null) c.ToggleView();
    }
    public void OnReloadButton() => Player?.GetComponent<PlayerShooter>()?.Reload();
    public void OnPickupButton() => Player?.GetComponent<Inventory>()?.PickupNearest(2.5f);
    public void OnSwitchWeaponButton() => Player?.GetComponent<Inventory>()?.SwitchWeapon();
}
