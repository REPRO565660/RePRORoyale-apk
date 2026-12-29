using UnityEngine;

/// Настройки игрока, сохраняются в PlayerPrefs.
public static class GameSettings
{
    private const string SensKey = "royale_sensitivity";

    /// Номера уровней качества: авто подбирает по скорости телефона
    public static readonly string[] QualityNames = { "Авто", "Низкое", "Среднее", "Высокое" };

    public static float Sensitivity
    {
        get => PlayerPrefs.GetFloat(SensKey, 1f);
        set => PlayerPrefs.SetFloat(SensKey, Mathf.Clamp(value, 0.3f, 2f));
    }

    /// Во сколько раз обзор быстрее или медленнее в прицеле
    public static float AimSensitivity
    {
        get => PlayerPrefs.GetFloat("royale_aim_sensitivity", 1f);
        set => PlayerPrefs.SetFloat("royale_aim_sensitivity", Mathf.Clamp(value, 0.3f, 2f));
    }

    public static float Music
    {
        get => PlayerPrefs.GetFloat("royale_music", 0.6f);
        set => PlayerPrefs.SetFloat("royale_music", Mathf.Clamp01(value));
    }

    public static float Sound
    {
        get => PlayerPrefs.GetFloat("royale_sound", 1f);
        set => PlayerPrefs.SetFloat("royale_sound", Mathf.Clamp01(value));
    }

    public static int Quality
    {
        get => PlayerPrefs.GetInt("royale_quality", 0);
        set => PlayerPrefs.SetInt("royale_quality", Mathf.Clamp(value, 0, QualityNames.Length - 1));
    }

    /// Уровень, который подобрал режим «Авто»: следующий матч начинается сразу с него
    public static int AutoLevel
    {
        get => PlayerPrefs.GetInt("royale_auto_level", 2);
        set => PlayerPrefs.SetInt("royale_auto_level", value);
    }

    public static int Fps
    {
        get => PlayerPrefs.GetInt("royale_fps", 60);
        set => PlayerPrefs.SetInt("royale_fps", value <= 30 ? 30 : 60);
    }

    public static bool ShowFps
    {
        get => PlayerPrefs.GetInt("royale_show_fps", 0) == 1;
        set => PlayerPrefs.SetInt("royale_show_fps", value ? 1 : 0);
    }

    /// Режим разработчика: кнопка DEV в бою, цифры и журнал ошибок. Сброс настроек его не трогает
    public static bool Dev
    {
        get => PlayerPrefs.GetInt("royale_dev", 0) == 1;
        set
        {
            PlayerPrefs.SetInt("royale_dev", value ? 1 : 0);
            if (!value) DevMode.Off();
        }
    }

    public static bool LeftFire
    {
        get => PlayerPrefs.GetInt("royale_left_fire", 1) == 1;
        set => PlayerPrefs.SetInt("royale_left_fire", value ? 1 : 0);
    }

    public static bool FirstPerson
    {
        get => PlayerPrefs.GetInt("royale_first_person", 1) == 1;
        set => PlayerPrefs.SetInt("royale_first_person", value ? 1 : 0);
    }

    public static void Reset()
    {
        foreach (string k in new[] { SensKey, "royale_aim_sensitivity", "royale_music", "royale_sound", "royale_quality",
            "royale_auto_level", "royale_fps", "royale_show_fps", "royale_left_fire", "royale_first_person" })
            PlayerPrefs.DeleteKey(k);
        Save();
    }

    public static void Save() => PlayerPrefs.Save();
}
