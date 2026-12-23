// Финальная обработка кадра: свечение, кинематографичный контраст, тёплый свет, холодные тени, виньетка, зерно.
Shader "Repro/Grade"
{
    Properties
    {
        _MainTex ("Кадр", 2D) = "white" {}
        _BloomTex ("Свечение", 2D) = "black" {}
        _Bloom ("Сила свечения", Float) = 0
        _Step ("Шаг размытия", Vector) = (0, 0, 0, 0)
        _Exposure ("Экспозиция", Float) = 1.12
        _Damage ("Ранение", Float) = 0
        _Grey ("Обесцвечивание", Float) = 0
    }
    SubShader
    {
        Cull Off ZWrite Off ZTest Always

        // 0: итоговый кадр
        Pass
        {
            CGPROGRAM
            #pragma vertex vert_img
            #pragma fragment frag
            #pragma target 3.0
            #include "UnityCG.cginc"
            sampler2D _MainTex, _BloomTex;
            float4 _MainTex_TexelSize;
            half _Exposure, _Damage, _Grey, _Bloom;

            half3 film (half3 x) { return saturate((x * (2.51 * x + 0.03)) / (x * (2.43 * x + 0.59) + 0.14)); }

            half4 frag (v2f_img i) : SV_Target
            {
                half3 c = tex2D(_MainTex, i.uv).rgb;
                // Лёгкая резкость; ограничена, чтобы у ярких краёв не было каймы
                float2 t = _MainTex_TexelSize.xy;
                half3 near = (tex2D(_MainTex, i.uv + float2(t.x, 0)).rgb + tex2D(_MainTex, i.uv - float2(t.x, 0)).rgb
                            + tex2D(_MainTex, i.uv + float2(0, t.y)).rgb + tex2D(_MainTex, i.uv - float2(0, t.y)).rgb) * 0.25;
                c += clamp((c - near) * 0.45, -0.25 * c, 0.25 * c);
                c += tex2D(_BloomTex, i.uv).rgb * _Bloom;
                c = film(c * _Exposure);
                half l = dot(c, half3(0.30, 0.59, 0.11));
                c = lerp(l.xxx, c, 1.06 - _Grey);
                c = lerp(c * half3(0.92, 1.00, 1.08), c * half3(1.05, 1.00, 0.94), smoothstep(0.02, 0.45, l));
                float2 v = i.uv - 0.5;
                half r = dot(v, v);
                c *= 1 - r * 0.55;
                c = lerp(c, half3(0.30, 0.02, 0.01) * (0.4 + l), saturate(_Damage * smoothstep(0.10, 0.48, r)));
                // Зерно пропорционально яркости: тени остаются чистыми
                float g = frac(sin(dot(i.uv + frac(_Time.y), float2(12.9898, 78.233))) * 43758.5453);
                c *= 1 + (g - 0.5) * 0.045;
                return half4(c, 1);
            }
            ENDCG
        }

        // 1: выделение ярких мест с уменьшением
        Pass
        {
            CGPROGRAM
            #pragma vertex vert_img
            #pragma fragment frag
            #include "UnityCG.cginc"
            sampler2D _MainTex;
            float4 _MainTex_TexelSize;
            half4 frag (v2f_img i) : SV_Target
            {
                float2 t = _MainTex_TexelSize.xy;
                half3 c = min(tex2D(_MainTex, i.uv + t * float2(-1, -1)).rgb, 8) + min(tex2D(_MainTex, i.uv + t * float2(1, -1)).rgb, 8)
                        + min(tex2D(_MainTex, i.uv + t * float2(-1, 1)).rgb, 8) + min(tex2D(_MainTex, i.uv + t * float2(1, 1)).rgb, 8);
                c *= 0.25;
                half m = max(c.r, max(c.g, c.b));
                return half4(c * saturate((m - 0.80) / max(m, 0.001)), 1);
            }
            ENDCG
        }

        // 2: размытие в одну сторону
        Pass
        {
            CGPROGRAM
            #pragma vertex vert_img
            #pragma fragment frag
            #include "UnityCG.cginc"
            sampler2D _MainTex;
            float4 _Step;
            half4 frag (v2f_img i) : SV_Target
            {
                float2 s = _Step.xy;
                half3 c = tex2D(_MainTex, i.uv).rgb * 0.227;
                c += (tex2D(_MainTex, i.uv + s * 1.385).rgb + tex2D(_MainTex, i.uv - s * 1.385).rgb) * 0.316;
                c += (tex2D(_MainTex, i.uv + s * 3.231).rgb + tex2D(_MainTex, i.uv - s * 3.231).rgb) * 0.0705;
                return half4(c, 1);
            }
            ENDCG
        }
    }
}
