using UnityEngine;

/// Финальная обработка кадра: мягкое свечение ярких мест и цветокоррекция. Одна на игру и проверочные снимки.
public static class Grade
{
    private static readonly int BloomId = Shader.PropertyToID("_BloomTex");
    private static readonly int StepId = Shader.PropertyToID("_Step");
    private static readonly int StrengthId = Shader.PropertyToID("_Bloom");

    public static Material Create()
    {
        Shader s = Resources.Load<Shader>("Shaders/ReproGrade");
        return s != null && s.isSupported ? new Material(s) : null;
    }

    public static void Blit(RenderTexture src, RenderTexture dst, Material m, bool bloom)
    {
        if (!bloom)
        {
            m.SetFloat(StrengthId, 0f);
            Graphics.Blit(src, dst, m, 0);
            return;
        }
        int w = Mathf.Max(8, src.width / 4), h = Mathf.Max(8, src.height / 4);
        RenderTexture a = RenderTexture.GetTemporary(w, h, 0, src.format), b = RenderTexture.GetTemporary(w, h, 0, src.format);
        a.filterMode = b.filterMode = FilterMode.Bilinear;
        Graphics.Blit(src, a, m, 1);
        for (int i = 0; i < 2; i++)
        {
            float k = 1f + i * 1.6f;
            m.SetVector(StepId, new Vector4(k / w, 0f));
            Graphics.Blit(a, b, m, 2);
            m.SetVector(StepId, new Vector4(0f, k / h));
            Graphics.Blit(b, a, m, 2);
        }
        m.SetTexture(BloomId, a);
        m.SetFloat(StrengthId, 0.55f);
        Graphics.Blit(src, dst, m, 0);
        RenderTexture.ReleaseTemporary(a);
        RenderTexture.ReleaseTemporary(b);
    }
}
