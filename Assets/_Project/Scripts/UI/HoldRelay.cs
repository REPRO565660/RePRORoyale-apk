using UnityEngine;
using UnityEngine.EventSystems;

/// Кнопка «Огонь»: пока палец держит кнопку, стрельба идёт. Нажатие и отпускание передаются в TouchInput.
public class HoldRelay : MonoBehaviour, IPointerDownHandler, IPointerUpHandler
{
    public void OnPointerDown(PointerEventData eventData)
    {
        if (TouchInput.Instance != null) TouchInput.Instance.OnFireDown();
    }

    public void OnPointerUp(PointerEventData eventData)
    {
        if (TouchInput.Instance != null) TouchInput.Instance.OnFireUp();
    }
}
