using UnityEngine;
using UnityEngine.Rendering;

/// Вид предмета на земле: модель, цветной столбик света по редкости. Далёкие предметы не рисуются.
public class LootGlow : MonoBehaviour
{
    private const float ViewDistance = 70f;
    private static Mesh beam;

    private Transform view;
    private Transform light_;
    private Renderer[] renderers;
    private float nextCheck;
    private bool shown = true;

    public void Build(ItemInstance item)
    {
        view = new GameObject("Вид").transform;
        view.SetParent(transform, false);
        view.localPosition = Vector3.down * 0.25f;
        view.localRotation = Quaternion.Euler(0f, Random.Range(0f, 360f), 0f);
        WorldArt.Item(item, view);

        Color c = item.IsWeapon || item.IsArmor ? item.GradeColor : item.IsHeal ? new Color(0.35f, 1f, 0.5f) : new Color(1f, 0.8f, 0.35f);
        light_ = new GameObject("Свет").transform;
        light_.SetParent(transform, false);
        light_.localPosition = Vector3.down * 0.25f;
        light_.gameObject.AddComponent<MeshFilter>().sharedMesh = Beam();
        MeshRenderer r = light_.gameObject.AddComponent<MeshRenderer>();
        r.sharedMaterial = ArtLib.Fx("fx_soft", true);
        r.shadowCastingMode = ShadowCastingMode.Off;
        r.receiveShadows = false;
        light_.localScale = new Vector3(0.5f, item.Grade == Rarity.Epic ? 2.4f : item.Grade == Rarity.Rare ? 1.8f : 1.1f, 1f);
        Mesh own = light_.GetComponent<MeshFilter>().mesh;
        var cols = new Color[own.vertexCount];
        for (int i = 0; i < cols.Length; i++) cols[i] = new Color(c.r, c.g, c.b, 0.55f);
        own.colors = cols;
        renderers = GetComponentsInChildren<Renderer>();
    }

    /// Вертикальная полоска: верх мягко гаснет
    private static Mesh Beam()
    {
        if (beam != null) return beam;
        beam = new Mesh { name = "Столбик света" };
        beam.vertices = new[] { new Vector3(-0.5f, 0f, 0f), new Vector3(0.5f, 0f, 0f), new Vector3(-0.5f, 1f, 0f), new Vector3(0.5f, 1f, 0f) };
        beam.uv = new[] { new Vector2(0f, 0.5f), new Vector2(1f, 0.5f), Vector2.up, Vector2.one };
        beam.triangles = new[] { 0, 2, 1, 1, 2, 3 };
        beam.RecalculateBounds();
        return beam;
    }

    private void LateUpdate()
    {
        Camera cam = Camera.main;
        if (cam == null || light_ == null) return;
        if (Time.time >= nextCheck)
        {
            nextCheck = Time.time + 0.4f + Random.value * 0.2f;
            bool near = (cam.transform.position - transform.position).sqrMagnitude < ViewDistance * ViewDistance;
            if (near != shown)
            {
                shown = near;
                foreach (Renderer r in renderers) r.enabled = near;
            }
        }
        if (!shown) return;
        Vector3 d = transform.position - cam.transform.position;
        d.y = 0f;
        if (d.sqrMagnitude > 0.01f) light_.rotation = Quaternion.LookRotation(d);
    }
}
