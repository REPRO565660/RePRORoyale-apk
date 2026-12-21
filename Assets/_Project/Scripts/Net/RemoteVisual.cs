using UnityEngine;

/// Персонаж другого игрока или бота на клиенте: только показ. Положение сглаживается между снимками.
public class RemoteVisual : MonoBehaviour
{
    private Vector3 target;
    private float targetYaw;
    private bool alive = true;
    private bool seen;

    public void SetState(Vector3 position, float yaw, bool isAlive)
    {
        target = position;
        targetYaw = yaw;
        if (!seen)
        {
            seen = true;
            transform.position = position;
            transform.rotation = Quaternion.Euler(0f, yaw, 0f);
        }
        if (alive != isAlive)
        {
            alive = isAlive;
            gameObject.SetActive(isAlive);
        }
    }

    private void Update()
    {
        float k = 1f - Mathf.Exp(-12f * Time.deltaTime);
        transform.position = Vector3.Lerp(transform.position, target, k);
        transform.rotation = Quaternion.Slerp(transform.rotation, Quaternion.Euler(0f, targetYaw, 0f), k);
    }
}
