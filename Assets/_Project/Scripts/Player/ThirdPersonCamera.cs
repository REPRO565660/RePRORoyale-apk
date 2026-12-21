using UnityEngine;

/// Камера от третьего лица за плечом. При прицеливании встаёт у глаз персонажа (вид от первого лица).
public class ThirdPersonCamera : MonoBehaviour
{
    [SerializeField] private float distance = 3.5f;
    [SerializeField] private float shoulderOffset = 0.6f;
    [SerializeField] private float minPitch = -40f;
    [SerializeField] private float maxPitch = 70f;
    [SerializeField] private LayerMask blockers = ~0;

    public Camera Cam { get; private set; }
    public Transform Target { get; set; }
    public ThirdPersonController Controller { get; set; }

    private float pitch = 12f;

    private void Awake()
    {
        Cam = GetComponent<Camera>();
    }

    private void LateUpdate()
    {
        if (Target == null || Cam == null) return;
        bool aiming = Controller != null && Controller.IsAiming;

        Vector2 look = TouchInput.Instance != null ? TouchInput.Instance.LookDelta : Vector2.zero;
        pitch = Mathf.Clamp(pitch - look.y * GameSettings.Sensitivity * 0.12f, minPitch, maxPitch);

        Quaternion rot = Quaternion.Euler(pitch, Target.eulerAngles.y, 0f);
        Vector3 pivot = Target.position + Vector3.up * (aiming ? 1.6f : 1.5f);
        Vector3 offset = aiming
            ? rot * new Vector3(0f, 0f, -0.05f)
            : rot * new Vector3(shoulderOffset, 0f, -distance);

        // Камера не проходит сквозь стены и ящики (корпус персонажа не считается препятствием)
        float len = offset.magnitude;
        Vector3 dir = offset / len;
        float clip = len;
        foreach (RaycastHit h in Physics.SphereCastAll(pivot, 0.2f, dir, len, blockers, QueryTriggerInteraction.Ignore))
        {
            if (h.collider.GetComponentInParent<Health>() != null) continue;
            clip = Mathf.Min(clip, h.distance);
        }

        transform.position = pivot + dir * Mathf.Max(0.05f, clip - 0.2f);
        Vector3 toPivot = pivot - transform.position;
        transform.rotation = toPivot.sqrMagnitude > 0.0001f ? Quaternion.LookRotation(toPivot) : rot;

        Cam.fieldOfView = Mathf.Lerp(Cam.fieldOfView, aiming ? 55f : 70f, Time.deltaTime * 8f);
    }
}
