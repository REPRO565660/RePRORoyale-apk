using UnityEngine;

/// Персонаж живого игрока по Wi-Fi на хосте. Положение задаёт его телефон; оружие, инвентарь и здоровье ведёт хост.
public class NetAvatar : MonoBehaviour
{
    private Vector3 target;
    private float yaw;
    private bool seen;
    private Health health;
    private SoldierModel model;

    public void SetInput(Vector3 position, float yawDegrees, bool crouch)
    {
        if (health == null) { health = GetComponent<Health>(); model = GetComponent<SoldierModel>(); }
        target = position;
        yaw = yawDegrees;
        health.AimHeight = crouch ? 0.8f : 1.2f;
        if (model != null) model.Crouching = crouch;
        if (seen && (transform.position - target).sqrMagnitude < 25f) return;
        seen = true;
        transform.SetPositionAndRotation(target, Quaternion.Euler(0f, yaw, 0f));
    }

    private void Update()
    {
        if (!seen || health.IsDead) return;
        float k = 1f - Mathf.Exp(-18f * Time.deltaTime);
        transform.position = Vector3.Lerp(transform.position, target, k);
        transform.rotation = Quaternion.Slerp(transform.rotation, Quaternion.Euler(0f, yaw, 0f), k);
    }
}
