using TMPro;
using UnityEngine;
using UnityEngine.SceneManagement;
using UnityEngine.UI;

/// Главное меню RePRO Royale: играть, чувствительность, About.
public class MainMenu : MonoBehaviour
{
    private const string MatchScene = "Island_Map01";

    [SerializeField] private Slider sensitivity;
    [SerializeField] private GameObject aboutPanel;
    [SerializeField] private TMP_Text aboutText;
    [SerializeField] private MenuScreen screen;

    private void Start()
    {
        if (sensitivity != null)
        {
            sensitivity.minValue = 0.3f;
            sensitivity.maxValue = 2f;
            sensitivity.value = GameSettings.Sensitivity;
            sensitivity.onValueChanged.AddListener(v => GameSettings.Sensitivity = v);
        }
        if (aboutPanel != null) aboutPanel.SetActive(false);
        if (aboutText != null)
            aboutText.text = "RePRO Royale\nВерсия 0.1 (прототип)\nРазработчик: RePRO Labs\nАвтор: REPRO5656\n© 2026";
    }

    public void Play()
    {
        GameSettings.Save();
        Go(() => SceneManager.LoadScene(MatchScene));
    }

    /// Кнопка «Игра по Wi-Fi» (OnClick)
    public void OpenLan() => Go(NetRoot.OpenLobby);

    private void Go(System.Action then)
    {
        if (screen != null) screen.Leave(then);
        else then();
    }

    /// Кнопка «Управление»: геймпад и назначение кнопок
    public void OpenControls()
    {
        if (controls == null) controls = ControlsPanel.Create(transform);
        controls.Open(UnityEngine.EventSystems.EventSystem.current != null ? UnityEngine.EventSystems.EventSystem.current.currentSelectedGameObject : null);
    }

    private ControlsPanel controls;

    /// Открыто окно поверх меню: выделение геймпада остаётся в нём
    public bool HasWindow => (controls != null && controls.IsOpen) || (aboutPanel != null && aboutPanel.activeSelf);

    public void OpenAbout()
    {
        if (aboutPanel == null) return;
        aboutPanel.SetActive(true);
        if (PadInput.Active) PadInput.Focus(aboutPanel.GetComponentInChildren<Button>().gameObject);
    }

    public void CloseAbout() { if (aboutPanel != null) aboutPanel.SetActive(false); }

    public void Quit()
    {
        GameSettings.Save();
        Application.Quit();
    }
}
