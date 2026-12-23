using System;
using System.Collections.Generic;
using System.Net;
using System.Net.Sockets;
using System.Text;
using TMPro;
using UnityEngine;
using UnityEngine.EventSystems;
using UnityEngine.Events;
using UnityEngine.SceneManagement;
using UnityEngine.UI;

/// Лобби матча по Wi-Fi. Весь интерфейс собирается кодом: в сцене «LanLobby» нужен один пустой объект с этим компонентом.
/// Экраны: старт (создать или найти), хост (игроки, боты, старт), поиск (список матчей и ввод IP).
public class LanLobby : MonoBehaviour
{
    private enum View { Start, Host, Join }

    private const int MaxBots = 20;
    private const int MaxRoomButtons = 8;

    private static readonly Color BackgroundColor = new Color(0.07f, 0.08f, 0.1f, 1f);
    private static readonly Color ButtonColor = new Color(0.2f, 0.32f, 0.45f, 1f);
    private static readonly Color FieldColor = new Color(0.16f, 0.17f, 0.21f, 1f);
    private static readonly Color HintColor = new Color(0.65f, 0.67f, 0.72f, 1f);

    private readonly Dictionary<View, RectTransform> views = new Dictionary<View, RectTransform>();
    private readonly List<Button> roomButtons = new List<Button>();
    private TMP_Text status;
    private TMP_InputField nameField;
    private TMP_InputField ipField;
    private TMP_Text hostInfo;
    private TMP_Text playersText;
    private TMP_Text botsText;
    private RectTransform roomBox;
    private string roomSignature;
    private string localAddress = "";
    private int bots = 10;
    private View current = View.Start;

    private void Awake()
    {
        if (FindObjectOfType<EventSystem>() == null)
            new GameObject("EventSystem", typeof(EventSystem), typeof(StandaloneInputModule));

        var canvasGo = new GameObject("LanCanvas", typeof(Canvas), typeof(CanvasScaler), typeof(GraphicRaycaster), typeof(Image));
        Canvas canvas = canvasGo.GetComponent<Canvas>();
        canvas.renderMode = RenderMode.ScreenSpaceOverlay;
        CanvasScaler scaler = canvasGo.GetComponent<CanvasScaler>();
        scaler.uiScaleMode = CanvasScaler.ScaleMode.ScaleWithScreenSize;
        scaler.referenceResolution = new Vector2(1920f, 1080f);
        scaler.matchWidthOrHeight = 0.5f;
        canvasGo.GetComponent<Image>().color = BackgroundColor;
        RectTransform root = canvasGo.GetComponent<RectTransform>();

        // Та же картинка, что на главном экране, но приглушённая: надписи остаются читаемыми
        var artGo = new GameObject("Картинка", typeof(RectTransform), typeof(RawImage));
        artGo.transform.SetParent(root, false);
        RawImage art = artGo.GetComponent<RawImage>();
        art.texture = Resources.Load<Texture2D>("Art/Menu/menu_bg");
        art.color = new Color(0.30f, 0.32f, 0.38f, 1f);
        art.raycastTarget = false;
        art.rectTransform.sizeDelta = new Vector2(2560f, 1440f);

        Sfx.Ambient("rain", 0.22f);
        Sfx.Music("music_menu", 0.55f, true, 2f);
        BuildStartView(root);
        BuildHostView(root);
        BuildJoinView(root);

        status = MakeText(root, "", 34f, TextAlignmentOptions.Center);
        RectTransform st = status.rectTransform;
        st.anchorMin = new Vector2(0f, 0f);
        st.anchorMax = new Vector2(1f, 0f);
        st.pivot = new Vector2(0.5f, 0f);
        st.offsetMin = new Vector2(40f, 12f);
        st.offsetMax = new Vector2(-40f, 90f);

        Show(View.Start);
    }

    private void Start()
    {
        NetRoot net = NetRoot.Instance;
        if (net != null && !string.IsNullOrEmpty(net.LastError))
        {
            SetStatus(net.LastError);
            net.LastError = "";
        }
    }

    private void OnDestroy()
    {
        if (NetRoot.Instance != null && NetRoot.Instance.Discovery != null)
            NetRoot.Instance.Discovery.StopListening();
    }

    private void Update()
    {
        // Геймпад: крестовина выбирает кнопки, если экран только что сменился — выделяем первую
        PadInput.Poll();
        EventSystem events = EventSystem.current;
        if (PadInput.Active && events != null && (events.currentSelectedGameObject == null || !events.currentSelectedGameObject.activeInHierarchy))
        {
            Button first = views[current].GetComponentInChildren<Button>();
            if (first != null) PadInput.Focus(first.gameObject);
        }

        NetRoot net = NetRoot.Instance;
        if (net == null) return;

        if (current == View.Host && net.Host != null)
        {
            hostInfo.text = "Ваш адрес: " + localAddress + "   порт " + NetPorts.Game;
            playersText.text = "Игроки (" + net.Host.PlayerCount + " из " + NetLimits.MaxHumans + "):\n" + HostPlayerList(net.Host);
            botsText.text = "Ботов: " + bots;
        }
        else if (current == View.Join)
        {
            RefreshRooms(net);
            LanClient c = net.Client;
            if (c != null)
            {
                if (c.Current == LanClient.State.Connecting) SetStatus("Подключаемся…");
                else if (c.Current == LanClient.State.InLobby)
                    SetStatus("Вы в лобби. Ботов в матче: " + (c.Lobby != null ? c.Lobby.bots : 0) + ". Ждём, пока хост начнёт матч");
                else if (c.Current == LanClient.State.Idle && c.Error.Length > 0) SetStatus(c.Error);
            }
        }
    }

    // ---- Экраны ----

    private void BuildStartView(Transform root)
    {
        RectTransform col = AddView(root, View.Start);
        MakeText(col, "RePRO Royale", 64f, TextAlignmentOptions.Center);
        MakeText(col, "Игра по Wi-Fi: без интернета и серверов", 36f, TextAlignmentOptions.Center).color = HintColor;
        nameField = MakeField(col, "Ваше имя", "Игрок");
        MakeButton(col, "Создать матч", OnCreateMatch);
        MakeButton(col, "Найти матч", OnFindMatches);
        MakeButton(col, "В главное меню", OnBackToMenu);
    }

    private void BuildHostView(Transform root)
    {
        RectTransform col = AddView(root, View.Host);
        MakeText(col, "Ваш матч", 56f, TextAlignmentOptions.Center);
        hostInfo = MakeText(col, "", 34f, TextAlignmentOptions.Center);
        playersText = MakeText(col, "", 36f, TextAlignmentOptions.TopLeft);

        RectTransform row = Row(col);
        MakeButton(row, "−", () => ChangeBots(-1)).GetComponent<LayoutElement>().preferredWidth = 140f;
        botsText = MakeText(row, "", 40f, TextAlignmentOptions.Center);
        botsText.gameObject.AddComponent<LayoutElement>().preferredWidth = 260f;
        MakeButton(row, "+", () => ChangeBots(1)).GetComponent<LayoutElement>().preferredWidth = 140f;

        MakeButton(col, "Начать матч", OnStartMatch);
        MakeButton(col, "Закрыть матч", OnCloseHost);
    }

    private void BuildJoinView(Transform root)
    {
        RectTransform col = AddView(root, View.Join);
        MakeText(col, "Матчи в Wi-Fi", 56f, TextAlignmentOptions.Center);
        roomBox = AddPlain(col);
        MakeText(col, "Не нашли свой матч? Введите IP хоста:", 34f, TextAlignmentOptions.Left);
        ipField = MakeField(col, "например 192.168.1.20", "");
        MakeButton(col, "Подключиться по IP", () => JoinAddress(ipField.text));
        MakeButton(col, "Назад", OnBackFromFind);
    }

    private RectTransform AddView(Transform root, View v)
    {
        var go = new GameObject(v.ToString(), typeof(RectTransform), typeof(VerticalLayoutGroup));
        go.transform.SetParent(root, false);
        RectTransform rt = go.GetComponent<RectTransform>();
        Stretch(rt);
        VerticalLayoutGroup vl = go.GetComponent<VerticalLayoutGroup>();
        vl.padding = new RectOffset(160, 160, 80, 180);
        vl.spacing = 18f;
        vl.childAlignment = TextAnchor.UpperCenter;
        vl.childControlWidth = true;
        vl.childControlHeight = true;
        vl.childForceExpandWidth = true;
        vl.childForceExpandHeight = false;
        views[v] = rt;
        go.SetActive(false);
        return rt;
    }

    private void Show(View v)
    {
        current = v;
        foreach (KeyValuePair<View, RectTransform> kv in views)
            kv.Value.gameObject.SetActive(kv.Key == v);
    }

    // ---- Действия ----

    private void OnCreateMatch()
    {
        if (NetRoot.Instance.StartHosting(PlayerName()))
        {
            localAddress = ComputeLocalAddress();
            NetRoot.Instance.Host.BotCount = bots;
            Show(View.Host);
            SetStatus("Ждём игроков. Можно начать и без них: матч дополнят боты.");
        }
        else SetStatus("Не удалось открыть порт " + NetPorts.Game + ". Проверьте Wi-Fi и не открыт ли уже матч.");
    }

    private void OnFindMatches()
    {
        try
        {
            NetRoot.Instance.Discovery.StartListening();
        }
        catch (Exception e)
        {
            SetStatus("Не удалось слушать Wi-Fi: " + e.Message);
            return;
        }
        roomSignature = null;
        Show(View.Join);
        SetStatus("Ищем матчи в этой Wi-Fi сети…");
    }

    private void OnBackFromFind()
    {
        NetRoot.Instance.Discovery.StopListening();
        NetRoot.Instance.Leave();
        Show(View.Start);
        SetStatus("");
    }

    private void OnCloseHost()
    {
        NetRoot.Instance.Leave();
        Show(View.Start);
        SetStatus("");
    }

    private void OnStartMatch()
    {
        if (NetRoot.Instance.StartMatch(bots)) SetStatus("Запускаем матч…");
        else SetStatus("Не получилось начать матч. Откройте его заново");
    }

    private void OnBackToMenu()
    {
        NetRoot.Instance.Discovery.StopListening();
        NetRoot.Instance.Leave();
        SceneManager.LoadScene(NetRoot.MenuScene);
    }

    private void ChangeBots(int delta)
    {
        bots = Mathf.Clamp(bots + delta, 0, MaxBots);
        if (NetRoot.Instance.Host != null) NetRoot.Instance.Host.BotCount = bots;
    }

    private void JoinAddress(string address)
    {
        address = (address ?? "").Trim();
        if (address.Length == 0)
        {
            SetStatus("Выберите матч из списка или введите IP хоста");
            return;
        }
        NetRoot.Instance.Discovery.StopListening();
        NetRoot.Instance.Join(address, PlayerName());
        SetStatus("Подключаемся к " + address + "…");
    }

    // ---- Списки ----

    private void RefreshRooms(NetRoot net)
    {
        List<LanDiscovery.Room> rooms = net.Discovery.SortedRooms();
        var sb = new StringBuilder();
        foreach (LanDiscovery.Room r in rooms)
            sb.Append(r.Address).Append('|').Append(r.Name).Append('|').Append(r.Players).Append(';');
        string sig = sb.ToString();
        if (sig == roomSignature) return;
        roomSignature = sig;

        foreach (Button b in roomButtons)
            if (b != null) Destroy(b.gameObject);
        roomButtons.Clear();

        int shown = 0;
        foreach (LanDiscovery.Room r in rooms)
        {
            if (shown++ >= MaxRoomButtons) break;
            string address = r.Address;
            string label = (string.IsNullOrEmpty(r.Name) ? "Матч" : r.Name) + "   " + r.Players + "/" + r.Max;
            roomButtons.Add(MakeButton(roomBox, label, () => JoinAddress(address)));
        }
        if (rooms.Count == 0) SetStatus("Матчей пока нет. Хост должен нажать «Создать матч» в этой же Wi-Fi");
    }

    private static string HostPlayerList(LanHost host)
    {
        var sb = new StringBuilder();
        sb.Append("• ").Append(host.HostName).Append(" (хост)");
        foreach (LanHost.Peer p in host.Peers)
            if (p.Slot >= 0) sb.Append("\n• ").Append(p.Name);
        return sb.ToString();
    }

    private string PlayerName()
    {
        string n = nameField != null ? nameField.text.Trim() : "";
        if (n.Length == 0) return "Игрок";
        return n.Length > 16 ? n.Substring(0, 16) : n;
    }

    private void SetStatus(string message)
    {
        if (status != null) status.text = message;
    }

    private static string ComputeLocalAddress()
    {
        try
        {
            foreach (IPAddress ip in Dns.GetHostEntry(Dns.GetHostName()).AddressList)
                if (ip.AddressFamily == AddressFamily.InterNetwork && !IPAddress.IsLoopback(ip))
                    return ip.ToString();
        }
        catch (Exception) { }
        return "не определён (посмотрите IP в настройках Wi-Fi)";
    }

    // ---- Постройка интерфейса ----

    private static void Stretch(RectTransform rt)
    {
        rt.anchorMin = Vector2.zero;
        rt.anchorMax = Vector2.one;
        rt.offsetMin = Vector2.zero;
        rt.offsetMax = Vector2.zero;
    }

    private static TMP_Text MakeText(Transform parent, string text, float size, TextAlignmentOptions align)
    {
        TMP_Text t = new GameObject("Текст", typeof(RectTransform)).AddComponent<TextMeshProUGUI>();
        t.transform.SetParent(parent, false);
        t.text = text;
        t.fontSize = size;
        t.alignment = align;
        t.color = Color.white;
        t.enableWordWrapping = true;
        return t;
    }

    private static Button MakeButton(Transform parent, string label, UnityAction onClick)
    {
        var go = new GameObject("Кнопка", typeof(RectTransform), typeof(Image), typeof(Button), typeof(LayoutElement));
        go.transform.SetParent(parent, false);
        go.GetComponent<Image>().color = ButtonColor;
        go.GetComponent<LayoutElement>().preferredHeight = 96f;
        Button b = go.GetComponent<Button>();
        b.onClick.AddListener(onClick);
        TMP_Text t = MakeText(go.transform, label, 40f, TextAlignmentOptions.Center);
        Stretch(t.rectTransform);
        t.raycastTarget = false;
        return b;
    }

    private static TMP_InputField MakeField(Transform parent, string hint, string value)
    {
        var go = new GameObject("Поле ввода", typeof(RectTransform), typeof(Image), typeof(LayoutElement));
        go.transform.SetParent(parent, false);
        go.GetComponent<Image>().color = FieldColor;
        go.GetComponent<LayoutElement>().preferredHeight = 96f;
        // Поле заполняем, пока объект выключен: TMP_InputField запускается при включении
        go.SetActive(false);

        var area = new GameObject("Текст поля", typeof(RectTransform), typeof(RectMask2D));
        area.transform.SetParent(go.transform, false);
        RectTransform areaRt = area.GetComponent<RectTransform>();
        Stretch(areaRt);
        areaRt.offsetMin = new Vector2(20f, 6f);
        areaRt.offsetMax = new Vector2(-20f, -6f);

        TMP_Text text = MakeText(areaRt, "", 40f, TextAlignmentOptions.MidlineLeft);
        Stretch(text.rectTransform);
        TMP_Text placeholder = MakeText(areaRt, hint, 40f, TextAlignmentOptions.MidlineLeft);
        Stretch(placeholder.rectTransform);
        placeholder.color = HintColor;

        TMP_InputField field = go.AddComponent<TMP_InputField>();
        field.textViewport = areaRt;
        field.textComponent = text;
        field.placeholder = placeholder;
        field.text = value;
        go.SetActive(true);
        return field;
    }

    private static RectTransform Row(Transform parent)
    {
        var go = new GameObject("Ряд", typeof(RectTransform), typeof(HorizontalLayoutGroup), typeof(LayoutElement));
        go.transform.SetParent(parent, false);
        go.GetComponent<LayoutElement>().preferredHeight = 96f;
        HorizontalLayoutGroup hl = go.GetComponent<HorizontalLayoutGroup>();
        hl.spacing = 16f;
        hl.childAlignment = TextAnchor.MiddleCenter;
        hl.childControlWidth = true;
        hl.childControlHeight = true;
        hl.childForceExpandWidth = false;
        hl.childForceExpandHeight = true;
        return go.GetComponent<RectTransform>();
    }

    private static RectTransform AddPlain(Transform parent)
    {
        var go = new GameObject("Список", typeof(RectTransform), typeof(VerticalLayoutGroup));
        go.transform.SetParent(parent, false);
        VerticalLayoutGroup vl = go.GetComponent<VerticalLayoutGroup>();
        vl.spacing = 12f;
        vl.childControlWidth = true;
        vl.childControlHeight = true;
        vl.childForceExpandWidth = true;
        vl.childForceExpandHeight = false;
        return go.GetComponent<RectTransform>();
    }
}
