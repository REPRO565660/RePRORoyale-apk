using System.Collections.Generic;
using UnityEngine;
using UnityEngine.EventSystems;

public enum PadAction
{
    Fire, Aim, Jump, Crouch, Reload, Swap, Pickup, Heal, Bag, Map, View, Menu,
    MoveUp, MoveDown, MoveLeft, MoveRight, LookUp, LookDown, LookLeft, LookRight,
}

/// Кнопка или ось геймпада: «b0» — кнопка 0, «a3+» — третья ось в плюс
public struct PadBinding
{
    public bool Axis;
    public int Index;
    public int Sign;

    public static PadBinding Button(int i) => new PadBinding { Index = i, Sign = 1 };
    public static PadBinding Stick(int axis, int sign) => new PadBinding { Axis = true, Index = axis, Sign = sign };

    public override string ToString() => Axis ? "a" + Index + (Sign > 0 ? "+" : "-") : "b" + Index;

    public bool Same(PadBinding o) => Axis == o.Axis && Index == o.Index && (!Axis || Sign == o.Sign);

    public static bool TryParse(string s, out PadBinding b)
    {
        b = default;
        if (string.IsNullOrEmpty(s) || s.Length < 2) return false;
        b.Axis = s[0] == 'a';
        b.Sign = s.EndsWith("-") ? -1 : 1;
        return int.TryParse(s.Substring(1).TrimEnd('+', '-'), out b.Index);
    }

    /// Сила нажатия от 0 до 1
    public float Value()
    {
        if (!Axis) return PadInput.ReadButton(Index) ? 1f : 0f;
        return Mathf.Clamp01(PadInput.ReadAxis(Index) * Sign);
    }
}

/// Геймпад PlayStation (DualShock 4, DualSense) и любой другой, подключённый к телефону по Bluetooth.
/// Кнопки переназначаются на экране «Управление» (ControlsPanel) и сохраняются на телефоне.
public static class PadInput
{
    public const int Buttons = 20;
    public const int Axes = 16;
    private const string Key = "royale_pad_";
    private const string SpeedKey = "royale_pad_speed";
    private const string InvertKey = "royale_pad_invert";
    private const float Dead = 0.16f;

    public static readonly PadAction[] All = (PadAction[])System.Enum.GetValues(typeof(PadAction));

    /// Последним трогали геймпад, а не экран: сенсорные кнопки скрываются
    public static bool Active { get; private set; }

    // Источник данных можно подменить: так самопроверка играет «виртуальным» геймпадом
    public static System.Func<int, bool> ButtonSource;
    public static System.Func<int, float> AxisSource;

    private static Dictionary<PadAction, PadBinding[]> map;
    private static readonly bool[] now = new bool[System.Enum.GetValues(typeof(PadAction)).Length];
    private static readonly bool[] before = new bool[now.Length];
    private static int frame = -1;
    private static bool axesMissing;

    public static float Speed
    {
        get => PlayerPrefs.GetFloat(SpeedKey, 1f);
        set => PlayerPrefs.SetFloat(SpeedKey, Mathf.Clamp(value, 0.3f, 2f));
    }

    public static bool InvertY
    {
        get => PlayerPrefs.GetInt(InvertKey, 0) == 1;
        set => PlayerPrefs.SetInt(InvertKey, value ? 1 : 0);
    }

    // ---- Чтение устройства ----

    public static bool ReadButton(int i)
    {
        if (ButtonSource != null) return ButtonSource(i);
        return i >= 0 && i < Buttons && Input.GetKey(KeyCode.JoystickButton0 + i);
    }

    /// Ось от -1 до 1, номера с единицы. Оси «Pad1…Pad16» добавляет в проект ReproBuild
    public static float ReadAxis(int i)
    {
        if (AxisSource != null) return AxisSource(i);
        if (axesMissing || i < 1 || i > Axes) return 0f;
        try
        {
            return Input.GetAxisRaw("Pad" + i);
        }
        catch (System.ArgumentException)
        {
            axesMissing = true;
            Debug.LogError("PadInput: в настройках ввода нет осей геймпада");
            return 0f;
        }
    }

    /// Название подключённого геймпада или пустая строка
    public static string DeviceName()
    {
        foreach (string n in Input.GetJoystickNames())
            if (!string.IsNullOrEmpty(n) && !n.StartsWith("uinput")) return n;
        return "";
    }

    // ---- Назначения ----

    /// По умолчанию у курков несколько вариантов: разные версии Android отдают их то кнопкой, то осью
    private static PadBinding[] Default(PadAction a)
    {
        PadBinding B(int i) => PadBinding.Button(i);
        PadBinding S(int i, int s) => PadBinding.Stick(i, s);
        switch (a)
        {
            case PadAction.Fire: return new[] { B(7), S(12, 1), S(8, 1) };
            case PadAction.Aim: return new[] { B(6), S(13, 1), S(7, 1) };
            case PadAction.Jump: return new[] { B(0) };
            case PadAction.Crouch: return new[] { B(1) };
            case PadAction.Reload: return new[] { B(2) };
            case PadAction.Swap: return new[] { B(3) };
            case PadAction.Bag: return new[] { B(4) };
            case PadAction.Pickup: return new[] { B(5) };
            case PadAction.Map: return new[] { B(11) };
            case PadAction.View: return new[] { B(9) };
            case PadAction.Heal: return new[] { S(6, -1) };
            case PadAction.Menu: return new[] { B(10) };
            case PadAction.MoveUp: return new[] { S(2, -1) };
            case PadAction.MoveDown: return new[] { S(2, 1) };
            case PadAction.MoveLeft: return new[] { S(1, -1) };
            case PadAction.MoveRight: return new[] { S(1, 1) };
            case PadAction.LookUp: return new[] { S(4, -1) };
            case PadAction.LookDown: return new[] { S(4, 1) };
            case PadAction.LookLeft: return new[] { S(3, -1) };
            default: return new[] { S(3, 1) };
        }
    }

    private static void Load()
    {
        if (map != null) return;
        map = new Dictionary<PadAction, PadBinding[]>();
        foreach (PadAction a in All)
            map[a] = PadBinding.TryParse(PlayerPrefs.GetString(Key + a, ""), out PadBinding b) ? new[] { b } : Default(a);
    }

    public static PadBinding[] Get(PadAction a)
    {
        Load();
        return map[a];
    }

    /// Назначает кнопку. Если она уже занята, действия меняются кнопками
    public static void Set(PadAction action, PadBinding binding)
    {
        Load();
        PadBinding[] old = map[action];
        foreach (PadAction other in All)
        {
            if (other == action || !Uses(other, binding)) continue;
            Save(other, old[0]);
        }
        Save(action, binding);
        PlayerPrefs.Save();
    }

    private static bool Uses(PadAction a, PadBinding b)
    {
        foreach (PadBinding x in map[a])
            if (x.Same(b)) return true;
        return false;
    }

    private static void Save(PadAction a, PadBinding b)
    {
        map[a] = new[] { b };
        PlayerPrefs.SetString(Key + a, b.ToString());
    }

    public static void ResetAll()
    {
        foreach (PadAction a in All) PlayerPrefs.DeleteKey(Key + a);
        PlayerPrefs.DeleteKey(SpeedKey);
        PlayerPrefs.DeleteKey(InvertKey);
        PlayerPrefs.Save();
        map = null;
    }

    public static string Title(PadAction a)
    {
        switch (a)
        {
            case PadAction.Fire: return "Огонь";
            case PadAction.Aim: return "Прицел (держать)";
            case PadAction.Jump: return "Прыжок";
            case PadAction.Crouch: return "Присесть";
            case PadAction.Reload: return "Перезарядка";
            case PadAction.Swap: return "Сменить оружие";
            case PadAction.Pickup: return "Подобрать";
            case PadAction.Heal: return "Лечиться";
            case PadAction.Bag: return "Рюкзак";
            case PadAction.Map: return "Карта";
            case PadAction.View: return "Вид: глаза / плечо";
            case PadAction.Menu: return "Пауза и настройки";
            case PadAction.MoveUp: return "Идти вперёд";
            case PadAction.MoveDown: return "Идти назад";
            case PadAction.MoveLeft: return "Идти влево";
            case PadAction.MoveRight: return "Идти вправо";
            case PadAction.LookUp: return "Смотреть вверх";
            case PadAction.LookDown: return "Смотреть вниз";
            case PadAction.LookLeft: return "Смотреть влево";
            default: return "Смотреть вправо";
        }
    }

    private static readonly string[] ButtonNames =
        { "Крестик", "Круг", "Квадрат", "Треугольник", "L1", "R1", "L2", "R2", "L3", "R3", "Options", "Share", "PS" };

    public static string Name(PadBinding b)
    {
        if (!b.Axis) return b.Index < ButtonNames.Length ? ButtonNames[b.Index] : "Кнопка " + (b.Index + 1);
        bool plus = b.Sign > 0;
        switch (b.Index)
        {
            case 1: return "Левый стик " + (plus ? "вправо" : "влево");
            case 2: return "Левый стик " + (plus ? "вниз" : "вверх");
            case 3: return "Правый стик " + (plus ? "вправо" : "влево");
            case 4: return "Правый стик " + (plus ? "вниз" : "вверх");
            case 5: return "Крестовина " + (plus ? "вправо" : "влево");
            case 6: return "Крестовина " + (plus ? "вниз" : "вверх");
            case 7: case 13: return "L2";
            case 8: case 12: return "R2";
            default: return "Ось " + b.Index + (plus ? " +" : " −");
        }
    }

    // ---- Состояние кадра ----

    public static float Value(PadAction a)
    {
        float v = 0f;
        foreach (PadBinding b in Get(a)) v = Mathf.Max(v, b.Value());
        return v;
    }

    /// Обновляет нажатия один раз за кадр; звать можно откуда угодно
    public static void Poll()
    {
        if (frame == Time.frameCount) return;
        frame = Time.frameCount;
        bool any = false;
        for (int i = 0; i < All.Length; i++)
        {
            before[i] = now[i];
            now[i] = Value(All[i]) > 0.5f;
            any |= now[i] && !before[i];
        }
        any |= Mathf.Abs(ReadAxis(5)) > 0.5f || Mathf.Abs(ReadAxis(6)) > 0.5f;       // крестовина в меню
        if (any) Active = true;
        else if (Input.touchCount > 0) Active = false;
    }

    public static bool Held(PadAction a)
    {
        Poll();
        return now[(int)a];
    }

    public static bool Down(PadAction a)
    {
        Poll();
        return now[(int)a] && !before[(int)a];
    }

    public static Vector2 Move() => Round(new Vector2(Value(PadAction.MoveRight) - Value(PadAction.MoveLeft), Value(PadAction.MoveUp) - Value(PadAction.MoveDown)));

    /// Обзор: у центра точный, у края быстрый
    public static Vector2 Look()
    {
        Vector2 v = Round(new Vector2(Value(PadAction.LookRight) - Value(PadAction.LookLeft), Value(PadAction.LookUp) - Value(PadAction.LookDown)));
        if (InvertY) v.y = -v.y;
        return v * Mathf.Lerp(0.35f, 1f, v.magnitude);
    }

    private static Vector2 Round(Vector2 v)
    {
        float m = v.magnitude;
        return m <= Dead ? Vector2.zero : v / m * Mathf.Clamp01((m - Dead) / (0.96f - Dead));
    }

    /// Во время боя кнопки интерфейса не должны ловить «Крестик»: выделение снимается, пока нет открытых окон
    public static void Focus(GameObject target)
    {
        EventSystem e = EventSystem.current;
        if (e != null && e.currentSelectedGameObject != target) e.SetSelectedGameObject(target);
    }
}
