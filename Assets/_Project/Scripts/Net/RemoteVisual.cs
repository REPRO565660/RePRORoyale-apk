using UnityEngine;

/// Персонаж другого игрока или бота на клиенте: только показ. Положение сглаживается между снимками,
/// выстрелы, оружие и смерть показывает SoldierModel по данным хоста.
public class RemoteVisual : MonoBehaviour
{
    private Vector3 target;
    private float targetYaw;
    private bool alive = true;
    private bool seen;
    private int shots;
    private float nextShot;
    private int pending;
    private SoldierModel model;

    public void SetState(Vector3 position, float yaw, bool isAlive, string weapon, int shotCount, bool crouch)
    {
        if (model == null) model = GetComponent<SoldierModel>();
        target = position;
        targetYaw = yaw;
        if (model != null) model.Crouching = crouch;
        if (!seen)
        {
            seen = true;
            shots = shotCount;
            transform.position = position;
            transform.rotation = Quaternion.Euler(0f, yaw, 0f);
        }
        if (model != null && !string.IsNullOrEmpty(weapon)) model.SetWeapon(weapon);
        if (shotCount != shots)
        {
            pending = Mathf.Clamp(shotCount - shots, 0, 4);
            shots = shotCount;
        }
        if (alive && !isAlive && model != null) model.Die();
        alive = isAlive;
    }

    private void Update()
    {
        if (!alive) return;
        float k = 1f - Mathf.Exp(-12f * Time.deltaTime);
        transform.position = Vector3.Lerp(transform.position, target, k);
        transform.rotation = Quaternion.Slerp(transform.rotation, Quaternion.Euler(0f, targetYaw, 0f), k);

        // Между двумя снимками могло быть несколько выстрелов: показываем их по очереди
        if (pending <= 0 || model == null || Time.time < nextShot) return;
        pending--;
        nextShot = Time.time + 0.09f;
        model.Fire();
        Vector3 from = model.Muzzle.position, dir = transform.forward;
        CombatFx fx = CombatFx.Get();
        fx.Muzzle(model.Health, model.WeaponId, from, dir, false, 1f);
        fx.Tracer(from, Physics.Raycast(from + dir, dir, out RaycastHit hit, 150f) ? hit.point : from + dir * 150f);
    }
}
