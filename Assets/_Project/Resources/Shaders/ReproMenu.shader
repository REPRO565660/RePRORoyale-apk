// Живая картинка главного экрана: объём по карте глубины, мерцание неона, дождь и отсвет молнии.
// Маска: R — глубина, G — неон, B — фон позади бойца.
Shader "Repro/Menu"
{
    Properties
    {
        _MainTex ("Картинка", 2D) = "black" {}
        _Mask ("Маска", 2D) = "black" {}
        _View ("Сдвиг XY, приближение Z", Vector) = (0, 0, 1, 0)
        _Neon ("Яркость неона", Float) = 0
        _Flash ("Молния", Float) = 0
        _Clock ("Время", Float) = 0
        _Aspect ("Ширина к высоте", Float) = 1.7778
    }
    SubShader
    {
        Tags { "Queue"="Transparent" "RenderType"="Transparent" "IgnoreProjector"="True" }
        Cull Off ZWrite Off ZTest [unity_GUIZTestMode] Blend Off
        Pass
        {
            CGPROGRAM
            #pragma vertex vert
            #pragma fragment frag
            #pragma target 3.0
            #include "UnityCG.cginc"
            sampler2D _MainTex, _Mask;
            float4 _View;
            float _Neon, _Flash, _Clock, _Aspect;

            struct v2f { float4 pos : SV_POSITION; float2 uv : TEXCOORD0; half4 col : COLOR; };
            v2f vert (appdata_full v)
            {
                v2f o;
                o.pos = UnityObjectToClipPos(v.vertex);
                o.uv = v.texcoord.xy;
                o.col = v.color;
                return o;
            }

            float hash (float n) { return frac(sin(n * 127.1 + 3.7) * 4375.85); }

            // Слой дождя: n — число колонок, len — длина капли, sp — скорость
            float rain (float2 p, float n, float len, float sp, float seed)
            {
                p.x += p.y * 0.07;
                float c = floor(p.x * n);
                float a = hash(c + seed), b = hash(c + seed + 57.0);
                float y = frac(p.y * 0.8 + _Clock * sp * (0.8 + 0.5 * a) + b * 9.0);
                float x = abs(frac(p.x * n) - 0.5 - (a - 0.5) * 0.7);
                float body = smoothstep(1.0 - len, 1.0, y) * smoothstep(1.0, 0.992, y);
                return body * smoothstep(0.11, 0.0, x) * step(0.42, b);
            }

            half4 frag (v2f i) : SV_Target
            {
                float2 focus = float2(0.74, 0.52);
                float2 uv = (i.uv - focus) / _View.z + focus;
                // Два шага вдоль сдвига: ближнее уходит сильнее дальнего
                float2 q = uv;
                q = uv - (tex2D(_Mask, q).r - 0.35) * _View.xy;
                half depth = tex2D(_Mask, q).r;
                q = uv - (depth - 0.35) * _View.xy;

                half3 mask = tex2D(_Mask, q).rgb;
                half3 c = tex2D(_MainTex, q).rgb;
                c += c * mask.g * _Neon;

                // Молния освещает город и кромку бойца
                half sky = mask.b * smoothstep(0.62, 0.95, q.x) * smoothstep(0.35, 0.95, q.y);
                c += _Flash * (sky * half3(0.05, 0.08, 0.14) + c * half3(0.75, 1.0, 1.35)) * smoothstep(0.30, 0.75, q.x);

                float2 p = float2(i.uv.x * _Aspect, i.uv.y);
                float far = rain(p, 95.0, 0.10, 1.5, 1.0) * 0.5 + rain(p * 1.02 + 3.1, 58.0, 0.14, 1.9, 20.0) * 0.75;
                float near = rain(p + 7.7, 19.0, 0.24, 2.6, 40.0);
                half3 lit = lerp(half3(0.16, 0.30, 0.42), half3(0.50, 0.24, 0.55), smoothstep(0.55, 0.95, i.uv.x));
                c += lit * (far * mask.b * 0.30 + near * 0.045) * (0.35 + 0.65 * smoothstep(0.2, 0.7, i.uv.x)) * (1.0 + _Flash);

                float2 v = i.uv - 0.5;
                c *= 1.0 - dot(v, v) * 0.45;
                return half4(c * i.col.rgb, 1);
            }
            ENDCG
        }
    }
}
