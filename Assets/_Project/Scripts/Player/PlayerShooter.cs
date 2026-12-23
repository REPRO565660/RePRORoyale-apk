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
    private ThirdPersonCamera view;
    private SoldierModel body;
    private bool wasHeld;
    private float nextClick;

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
        if (input == null || ShotCamera == null || !controller.IsAlive || inventory.IsUsing
            || (MatchManager.Instance != null && MatchManager.Instance.Intro))
        {
            wasHeld = false;
            return;
        }

        bool held = input.FireHeld;
        bool pressed = held && !wasHeld;
        wasHeld = held;
        if (!held || (!weapon.Automatic && !pressed)) return;

        if (view == null) view = ShotCamera.GetComponent<ThirdPersonCamera>();
        if (body == null) body = GetComponent<SoldierModel>();
        Ray ray = ShotCamera.ViewportPointToRay(new Vector3(0.5f, 0.5f, 0f));
        if (view != null)
        {
            // Из-за плеча луч начинается на уровне бойца: стена за спиной не мешает
            ray.origin += ray.direction * Mathf.Max(0f, Vector3.Dot(view.EyePosition - ray.origin, ray.direction));
            weapon.Precise = controller.IsAiming;
        }
        bool first = view != null && view.FirstPerson && view.View != null;
        weapon.MuzzleOverride = first ? view.View.Muzzle : null;
        weapon.MuzzleScale = first ? view.View.Scale : 1f;

        string id = weapon.Item != null ? weapon.Item.Def.Id : "";
        if (weapon.Item != null && weapon.Ammo <= 0 && !weapon.IsReloading && Time.time > nextClick)
        {
            nextClick = Time.time + 0.4f;
            Sfx.Ui("empty", 0.5f);
        }
        if (!weapon.TryFire(ray, health) || view == null) return;
        view.AddRecoil(id);
        if (first) view.View.EjectShell();
    }

    public void Reload() => weapon.Reload();
}
