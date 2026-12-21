using UnityEngine;

/// Персонаж живого игрока по Wi-Fi на хосте. Положение задаёт его телефон; оружие, инвентарь и здоровье ведёт хост.
public class NetAvatar : MonoBehaviour
{
    public void SetInput(Vector3 position, float yaw)
    {
        transform.position = position;
        transform.rotation = Quaternion.Euler(0f, yaw, 0f);
    }
}
