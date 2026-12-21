using UnityEngine;

/// Настройки игрока, сохраняются в PlayerPrefs.
public static class GameSettings
{
    private const string SensKey = "royale_sensitivity";

    public static float Sensitivity
    {
        get => PlayerPrefs.GetFloat(SensKey, 1f);
        set => PlayerPrefs.SetFloat(SensKey, Mathf.Clamp(value, 0.3f, 2f));
    }

    public static void Save() => PlayerPrefs.Save();
}
