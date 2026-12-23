using System.Collections;
using TMPro;
using UnityEngine;
using UnityEngine.SceneManagement;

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

    private const float PickRange = 2.5f;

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
        else ammoText.text = $"<size=150%><b>{w.Ammo}</b></size> / {w.Reserve}\n<size=75%>{active.Title}{(w.IsReloading ? "  перезарядка…" : "")}</size>";

        if (inv.IsUsing)
        {
            promptText.text = "Лечение…";
            return;
        }

        ItemPickup near = LootManager.Instance != null ? LootManager.Instance.Nearest(p.transform.position, PickRange) : null;
        if (near == null)
        {
            promptText.text = "";
            return;
        }
        bool swap = near.Item.IsWeapon && !inv.HasFreeWeaponSlot;
        promptText.text = $"[Подобрать] {near.Item.Title}" + (swap ? $"  (заменит {active.Def.Name})" : "");
    }

    private void OnEnded(bool won, int place)
    {
        StartCoroutine(ShowResult(won, place));
    }

    /// Итог появляется после киношной паузы
    private IEnumerator ShowResult(bool won, int place)
    {
        yield return new WaitForSecondsRealtime(3.4f);
        resultPanel.SetActive(true);
        string kills = $"\nУбийств: {match.Kills}";
        resultText.text = won
            ? "Победа!\nВы остались последним." + kills
            : $"Вы выбыли\nместо {place} из {match.TotalPlayers}" + kills;
    }

    public void Restart()
    {
        if (!NetSession.Active) SceneManager.LoadScene(SceneManager.GetActiveScene().name);
    }

    public void BackToMenu()
    {
        NetRoot.LeaveSession();
        SceneManager.LoadScene("MainMenu");
    }
}
