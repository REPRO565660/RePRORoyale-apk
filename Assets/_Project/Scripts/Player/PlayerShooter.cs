using UnityEngine;

/// Стрельба игрока: луч из центра экрана камеры. Полуавтомат — один выстрел на нажатие.
/// Во время лечения не стреляет.
public class PlayerShooter : MonoBehaviour
{
    public Camera ShotCamera { get; set; }

    private Weapon weapon;
    private Health health;
    private Inventory inventory;
    private ThirdPersonController controller;
    private bool wasHeld;

    private void Awake()
    {
        weapon = GetComponent<Weapon>();
        health = GetComponent<Health>();
        inventory = GetComponent<Inventory>();
        controller = GetComponent<ThirdPersonController>();
    }

    private void Update()
    {
        TouchInput input = TouchInput.Instance;
        if (input == null || ShotCamera == null || !controller.IsAlive || inventory.IsUsing)
        {
            wasHeld = false;
            return;
        }

        bool held = input.FireHeld;
        bool pressed = held && !wasHeld;
        wasHeld = held;
        if (!held || (!weapon.Automatic && !pressed)) return;

        weapon.TryFire(ShotCamera.ViewportPointToRay(new Vector3(0.5f, 0.5f, 0f)), health);
    }

    public void Reload() => weapon.Reload();
}
