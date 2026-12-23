// Финальная обработка кадра: кинематографичный контраст, тёплый свет, холодные тени, виньетка, зерно.
Shader "Repro/Grade"
{
    Properties
    {
        _MainTex ("Кадр", 2D) = "white" {}
        _Exposure ("Экспозиция", Float) = 1.05
        _Damage ("Ранение", Float) = 0
        _Grey ("Обесцвечивание", Float) = 0
    }
    SubShader
    {
        Cull Off ZWrite Off ZTest Always
        Pass
        {
            CGPROGRAM
            #pragma vertex vert_img
            #pragma fragment frag
            #pragma target 3.0
            #include "UnityCG.cginc"
            sampler2D _MainTex;
            half _Exposure, _Damage, _Grey;

            half3 film (half3 x) { return saturate((x * (2.51 * x + 0.03)) / (x * (2.43 * x + 0.59) + 0.14)); }

            half4 frag (v2f_img i) : SV_Target
            {
                half3 c = tex2D(_MainTex, i.uv).rgb;
                c = film(c * _Exposure);
                half l = dot(c, half3(0.30, 0.59, 0.11));
                c = lerp(l.xxx, c, 1.08 - _Grey);
                c = lerp(c * half3(0.90, 1.00, 1.08), c * half3(1.06, 1.00, 0.92), smoothstep(0.05, 0.65, l));
                float2 v = i.uv - 0.5;
                half r = dot(v, v);
                c *= 1 - r * 0.62;
                c = lerp(c, half3(0.30, 0.02, 0.01) * (0.4 + l), saturate(_Damage * smoothstep(0.10, 0.48, r)));
                float g = frac(sin(dot(i.uv + frac(_Time.y), float2(12.9898, 78.233))) * 43758.5453);
                c += (g - 0.5) * 0.018;
                return half4(c, 1);
            }
            ENDCG
        }
    }
}
