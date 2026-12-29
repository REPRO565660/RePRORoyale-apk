#if UNITY_STANDALONE
using System.Collections;
using System.IO;
using UnityEngine;
using UnityEngine.AI;
using UnityEngine.SceneManagement;

/// Самопроверка игры на сборочной машине (в APK не входит): запускает настоящий матч, управляет бойцом
/// и сохраняет кадры. Запуск: игра -probe папка
public class Probe : MonoBehaviour
{
    private string folder;
    private Camera eye;
    private int mask;

    [RuntimeInitializeOnLoadMethod(RuntimeInitializeLoadType.AfterSceneLoad)]
    private static void Boot()
    {
        string[] a = System.Environment.GetCommandLineArgs();
        int i = System.Array.IndexOf(a, "-probe");
        if (i < 0 || i + 1 >= a.Length) return;
        Probe p = new GameObject("Проверка").AddComponent<Probe>();
        p.folder = a[i + 1];
        DontDestroyOnLoad(p.gameObject);
    }

    private IEnumerator Start()
    {
        Directory.CreateDirectory(folder);
        yield return new WaitForSecondsRealtime(4f);
        yield return Shot("a-menu");
        PadInput.ReadAxis(1);        // нет осей в настройках ввода — будет ошибка в журнале
        FindObjectOfType<MainMenu>().OpenSettings();
        yield return Frames(5);
        yield return Shot("a0-settings");
        FindObjectOfType<SettingsPanel>().Close();
        FindObjectOfType<MainMenu>().OpenControls();
        yield return Frames(20);
        yield return Shot("a1-controls");
        SceneManager.LoadScene("LanLobby");
        yield return new WaitForSecondsRealtime(1f);
        yield return Shot("a2-lobby");
        SceneManager.LoadScene("Island_Map01");
        yield return null;
        yield return null;
        yield return new WaitForSecondsRealtime(1.6f);
        yield return Shot("b-intro1");
        yield return new WaitForSecondsRealtime(3.2f);
        yield return Shot("c-intro2");
        while (MatchManager.Instance.Intro) yield return null;
        Application.targetFrameRate = -1;
        Time.captureFramerate = 15;
        // Видеокарты на сборочной машине нет: подробная картинка рисуется только в снятых кадрах
        eye = Camera.main;
        mask = eye.cullingMask;
        foreach (GraphicsTuning g in FindObjectsOfType<GraphicsTuning>()) g.enabled = false;
        eye.cullingMask = 0;

        MatchManager m = MatchManager.Instance;
        ThirdPersonController p = m.Player;
        TouchInput t = TouchInput.Instance;
        yield return Frames(12);
        yield return Shot("d-start");

        // «Виртуальный» геймпад: стики, прыжок, присед, огонь, прицел
        var axes = new float[PadInput.Axes + 1];
        var keys = new bool[PadInput.Buttons];
        PadInput.AxisSource = i => axes[i];
        PadInput.ButtonSource = i => keys[i];
        Vector3 from = p.transform.position;
        axes[2] = -1f;
        yield return Frames(20);
        axes[2] = 0f;
        float walked = Vector3.Distance(from, p.transform.position), yaw = p.transform.eulerAngles.y;
        axes[3] = 1f;
        yield return Frames(6);
        axes[3] = 0f;
        float turned = Mathf.DeltaAngle(yaw, p.transform.eulerAngles.y);
        keys[1] = true;
        yield return Frames(2);
        keys[1] = false;
        bool crouched = p.IsCrouching;
        yield return Frames(2);
        keys[1] = true;
        yield return Frames(2);
        keys[1] = false;
        keys[6] = true;
        yield return Frames(3);
        bool aimed = p.IsAiming;
        keys[6] = false;
        yield return Frames(2);
        int before = p.GetComponent<Weapon>().ShotCount;
        keys[7] = true;
        yield return Frames(6);
        keys[7] = false;
        yield return Shot("d2-pad");
        Debug.Log("PROBE геймпад: прошёл " + walked.ToString("0.0") + " м, повернул на " + turned.ToString("0") + "°, присел " + crouched
            + ", прицел " + aimed + " и снят " + !p.IsAiming + ", выстрелов " + (p.GetComponent<Weapon>().ShotCount - before) + ", экранные кнопки скрыты " + PadInput.Active);
        PadInput.AxisSource = null;
        PadInput.ButtonSource = null;

        // Свой автомат и бой: трое ботов рядом
        Inventory inv = p.GetComponent<Inventory>();
        var rifle = new ItemInstance(ItemCatalog.Rifle, Rarity.Epic);
        inv.Add(rifle);
        inv.Add(new ItemInstance(ItemCatalog.AmmoRifle, Rarity.Common, 90));
        inv.SelectWeapon(1);
        p.Health.Heal(100f);
        yield return Frames(15);
        t.SimMove = new Vector2(0.2f, 1f);
        yield return Frames(20);
        yield return Shot("e-run");
        // Смена оружия кнопкой и подбор вещи, на которую смотрит боец
        string held = inv.ActiveWeapon.Def.Id;
        t.OnSwitchWeaponButton();
        yield return Frames(6);
        string swapped = inv.ActiveWeapon.Def.Id;
        yield return Shot("e1-swap");
        t.OnSwitchWeaponButton();
        yield return Frames(6);
        t.SimMove = Vector2.zero;
        int bag = inv.Backpack.Count;
        LootManager.Instance.Drop(new ItemInstance(ItemCatalog.Medkit, Rarity.Common), p.transform.position + p.transform.forward * 1.8f);
        yield return Frames(3);
        ItemPickup seen = LootManager.Instance.InSight(p.transform);
        yield return Shot("e2-loot");
        t.OnPickupButton();
        yield return Frames(3);
        Debug.Log("PROBE оружие: " + held + " → " + swapped + " → " + inv.ActiveWeapon.Def.Id + ", вижу вещь: " + (seen != null ? seen.Item.Title : "нет")
            + ", рюкзак " + bag + " → " + inv.Backpack.Count + ", вещей на острове " + LootManager.Instance.All.Count);
        t.SimMove = Vector2.zero;
        MapHud.Toggle();
        yield return Frames(3);
        yield return Shot("e3-map");
        MapHud.Toggle();
        Hud hud = FindObjectOfType<Hud>();
        hud.OpenPause();
        yield return Frames(3);
        yield return Shot("e4-pause");
        float paused = Time.timeScale;
        hud.OpenPause();
        Debug.Log("PROBE пауза: время " + paused + " → " + Time.timeScale + ", карта закрыта " + !MapHud.IsOpen + ", точек интереса " + m.Pois.Count);
        int near = 0;
        foreach (Health h in m.Entities)
        {
            if (h == p.Health || h.IsDead || near >= 3) continue;
            Vector3 want = p.transform.position + p.transform.forward * (11f + near * 4f) + p.transform.right * (near - 1) * 4.5f;
            if (!NavMesh.SamplePosition(want, out NavMeshHit hit, 6f, NavMesh.AllAreas)) continue;
            h.GetComponent<NavMeshAgent>().Warp(hit.position);
            near++;
        }
        yield return Frames(10);
        for (int i = 0; i < 6; i++)
        {
            Aim(p, m);
            t.SimFire = true;
            yield return Frames(4);
            yield return Shot("f-fight" + i);
            p.Health.Heal(100f);
            t.SimFire = i % 3 != 2;
            yield return Frames(4);
        }
        t.SimFire = false;
        ThirdPersonCamera rig = FindObjectOfType<ThirdPersonCamera>();
        Debug.Log("PROBE оружие в руках после боя: " + (rig.View != null && rig.View.InPlace ? "на месте" : "ПРОПАЛО"));
        p.ToggleAim();
        yield return Frames(12);
        yield return Shot("g-ads");
        p.ToggleAim();
        p.GetComponent<PlayerShooter>().Reload();
        yield return Frames(14);
        yield return Shot("h-reload");
        t.OnViewButton();
        t.SimMove = new Vector2(-0.3f, 1f);
        yield return Frames(16);
        yield return Shot("i-third");
        t.SimMove = Vector2.zero;
        p.ToggleCrouch();
        yield return Frames(14);
        yield return Shot("j-crouch");
        Debug.Log("PROBE живых " + m.AliveCount + " из " + m.TotalPlayers + ", убийств " + m.Kills + ", рендереров " + FindObjectsOfType<Renderer>().Length);
        // Режим разработчика: каждая помощь действительно работает и выключается вместе с режимом
        GameSettings.Dev = true;
        yield return Frames(6);
        yield return Shot("j1-dev");
        DevMode.God = DevMode.Ammo = DevMode.Peace = DevMode.ZoneFrozen = DevMode.Reveal = true;
        DevPanel.Toggle();
        yield return Frames(3);
        yield return Shot("j2-devpanel");
        bool stopped = Time.timeScale == 0f;
        DevPanel.Toggle();
        p.Health.TakeDamage(9999f, BodyPart.Zone, null);
        bool god = p.IsAlive;
        DevMode.GiveWeapon();
        Weapon gun = p.GetComponent<Weapon>();
        int mag = gun.Ammo, shots = gun.ShotCount;
        yield return Frames(20);
        gun.TryFire(new Ray(p.transform.position + Vector3.up * 1.5f, p.transform.forward), p.Health);
        bool endless = gun.ShotCount == shots + 1 && gun.Ammo == mag;
        Vector3 was = p.transform.position;
        float left = SafeZone.Instance.TimeLeft;
        string place = DevMode.NextPlace;
        DevMode.Travel();
        yield return Frames(12);
        float flown = Vector3.Distance(was, p.transform.position);
        Vector3 goal = m.Pois[System.Array.IndexOf(IslandBuilder.PoiNames, place)] - p.transform.position;
        goal.y = 0f;
        bool frozen = Mathf.Approximately(left, SafeZone.Instance.TimeLeft);
        int called = DevMode.CallBots();
        MapHud.Toggle();
        yield return Frames(3);
        yield return Shot("j3-devmap");
        MapHud.Toggle();
        GameSettings.Dev = false;
        yield return Frames(3);
        GameSettings.Dev = true;
        bool forgot = !(DevMode.God || DevMode.Ammo || DevMode.Peace || DevMode.ZoneFrozen || DevMode.Reveal);
        GameSettings.Dev = false;
        Debug.Log("PROBE разработчик: пауза " + stopped + ", бессмертие " + god + ", патроны " + endless + ", перенос в «" + place + "» на " + flown.ToString("0") + " м, до него " + goal.magnitude.ToString("0") + " м, на земле " + p.IsGrounded
            + ", зона стоит " + frozen + ", ботов позвано " + called + ", сборка " + DevMode.Build + ", после выключения помощь снята " + forgot);
        p.Health.TakeDamage(9999f, BodyPart.Zone, null);
        Time.captureFramerate = 0;
        yield return new WaitForSecondsRealtime(2.5f);
        yield return Shot("k-dead");
        yield return new WaitForSecondsRealtime(2.5f);
        yield return Shot("l-result");
        Debug.Log("PROBE конец");
        Application.Quit();
    }

    /// Поворачивает бойца к ближайшему живому врагу
    private static void Aim(ThirdPersonController p, MatchManager m)
    {
        Health best = null;
        float d = 60f;
        foreach (Health h in m.Entities)
        {
            float k = Vector3.Distance(h.transform.position, p.transform.position);
            if (h == p.Health || h.IsDead || k > d) continue;
            best = h;
            d = k;
        }
        if (best == null) return;
        Vector3 to = best.transform.position - p.transform.position;
        to.y = 0f;
        p.transform.rotation = Quaternion.LookRotation(to);
    }

    private static IEnumerator Frames(int n)
    {
        for (int i = 0; i < n; i++) yield return null;
    }

    private IEnumerator Shot(string name)
    {
        if (eye != null)
        {
            eye.cullingMask = mask;
            yield return null;
        }
        Debug.developerConsoleVisible = false;      // ошибки и так есть в журнале
        yield return new WaitForEndOfFrame();
        Texture2D tex = ScreenCapture.CaptureScreenshotAsTexture();
        File.WriteAllBytes(Path.Combine(folder, name + ".jpg"), ImageConversion.EncodeToJPG(tex, 80));
        Destroy(tex);
        if (eye != null) eye.cullingMask = 0;
        Debug.Log("PROBE кадр " + name + " на " + Time.realtimeSinceStartup.ToString("0") + " с");
    }
}
#endif
