using System.Collections;
using TMPro;
using UnityEngine;
using UnityEngine.EventSystems;
using UnityEngine.SceneManagement;
using UnityEngine.UI;

/// HUD прототипа: здоровье с бронёй, оружие и патроны, подсказка подбора, живые, фаза зоны и итог матча.
public class Hud : MonoBehaviour
{
    [SerializeField] private MatchManager match;
    [SerializeField] private SafeZone zone;
    [SerializeField] private TMP_Text hpText;
    [SerializeField] private TMP_Text ammoText;
    [SerializeField] private TMP_Text promptText;      // «[Подобрать] …» рядом с предметом
    [SerializeField] private TMP_Text aliveText;
    [SerializeField] private TMP_Text zoneText;
    [SerializeField] private GameObject resultPanel;
    [SerializeField] private TMP_Text resultText;

    private bool shown;
    private InventoryPanel bag;

    private void Start()
    {
        resultPanel.SetActive(false);
        match.Ended += OnEnded;
        CombatHud combat = CombatHud.Create(GetComponent<Canvas>(), match);
        Transform buttons = transform.Find("Управление");
        if (buttons != null) combat.SetControls(buttons.GetComponent<CanvasGroup>());
    }

    private void OnDestroy()
    {
        if (match != null) match.Ended -= OnEnded;
    }

    private void Update()
    {
        ThirdPersonController p = match.Player;
        if (p != null) UpdatePlayer(p);
        // Кнопка «Назад» телефона: закрыть карту или настройки, иначе — пауза
        if (Input.GetKeyDown(KeyCode.Escape))
        {
            if (DevPanel.IsOpen) DevPanel.CloseIfOpen();
            else if (MapHud.IsOpen) MapHud.Toggle();
            else OpenPause();
        }

        // Геймпад: в бою интерфейс не выделен, на экране итога выделена первая кнопка
        if (bag == null) bag = GetComponent<InventoryPanel>();
        if (shown && PadInput.Active)
        {
            if (EventSystem.current != null && EventSystem.current.currentSelectedGameObject == null)
                PadInput.Focus(resultPanel.GetComponentInChildren<Button>().gameObject);
        }
        else if (!shown && (bag == null || !bag.IsOpen) && !SettingsPanel.AnyOpen)
        {
            PadInput.Focus(null);
        }
        aliveText.text = $"Живых: {match.AliveCount} из {match.TotalPlayers}   Убийств: {match.Kills}";
        zoneText.text = $"Зона: фаза {zone.PhaseNumber}, сужение через {Mathf.CeilToInt(zone.TimeLeft)} с";
    }

    private void UpdatePlayer(ThirdPersonController p)
    {
        Health h = p.Health;
        Inventory inv = p.GetComponent<Inventory>();
        Weapon w = p.GetComponent<Weapon>();

        string hp = $"{Mathf.CeilToInt(h.CurrentHealth)}";
        if (h.CurrentVest > 0f) hp += $"   жилет {Mathf.CeilToInt(h.CurrentVest)}";
        if (h.CurrentHelmet > 0f) hp += $"   шлем {Mathf.CeilToInt(h.CurrentHelmet)}";
        hpText.text = hp;

        ItemInstance active = inv.ActiveWeapon;
        if (active == null) ammoText.text = "Без оружия";
        else ammoText.text = $"<size=150%><b>{w.Ammo}</b></size> / {w.Reserve}\n<size=75%>{(w.IsReloading ? "перезарядка…" : active.Title)}</size>";

        if (inv.IsUsing)
        {
            promptText.text = "Лечение…";
            return;
        }

        ItemPickup near = LootManager.Instance != null ? LootManager.Instance.InSight(p.transform) : null;
        if (near == null)
        {
            promptText.text = "";
            return;
        }
        bool swap = near.Item.IsWeapon && !inv.HasFreeWeaponSlot;
        promptText.text = $"[{(PadInput.Active ? PadInput.Name(PadInput.Get(PadAction.Pickup)[0]) : "Подобрать")}] {near.Item.Title}" + (swap ? $"  (заменит {active.Def.Name})" : "");
    }

    private void OnEnded(bool won, int place)
    {
        if (bag != null && bag.IsOpen) bag.TogglePanel();
        if (MapHud.IsOpen) MapHud.Toggle();
        DevPanel.CloseIfOpen();
        if (settings != null && settings.IsOpen) settings.Close();
        StartCoroutine(ShowResult(won, place));
    }

    /// Итог появляется после киношной паузы
    private IEnumerator ShowResult(bool won, int place)
    {
        yield return new WaitForSecondsRealtime(3.4f);
        Transform again = resultPanel.transform.Find("Играть снова");
        if (again != null) again.gameObject.SetActive(!NetSession.Active);     // по Wi-Fi матч заново начинает хост из лобби
        resultPanel.SetActive(true);
        shown = true;
        string kills = $"\nУбийств: {match.Kills}";
        resultText.text = won
            ? "Победа!\nВы остались последним." + kills
            : $"Вы выбыли\nместо {place} из {match.TotalPlayers}" + kills;
    }

    public void Restart()
    {
        if (!NetSession.Active) SceneManager.LoadScene(SceneManager.GetActiveScene().name);
    }

    /// Кнопка меню в бою: пауза, настройки и выход. Второе нажатие закрывает
    public void OpenPause()
    {
        if (DevPanel.IsOpen) { DevPanel.CloseIfOpen(); return; }
        if (settings != null && settings.IsOpen)
        {
            if (settings.gameObject.activeSelf && !settings.ControlsOpen) settings.Close();
            return;
        }
        if (shown || match.Intro || match.Player == null || !match.Player.IsAlive || match.Finished) return;
        if (settings == null) settings = SettingsPanel.Create(transform, BackToMenu);
        settings.Open(null);
    }

    private SettingsPanel settings;

    public void BackToMenu()
    {
        NetRoot.LeaveSession();
        SceneManager.LoadScene("MainMenu");
    }
}
