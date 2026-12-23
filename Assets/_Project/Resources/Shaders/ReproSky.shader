// Небо: золотой час, солнце с ореолом, медленные облака, дымка у горизонта.
Shader "Repro/Sky"
{
    Properties
    {
        _Top ("Зенит", Color) = (0.16,0.27,0.45,1)
        _Mid ("Небо", Color) = (0.42,0.52,0.62,1)
        _Haze ("Горизонт", Color) = (0.86,0.70,0.52,1)
        _SunDir ("Солнце", Vector) = (0,0.4,1,0)
        _SunColor ("Цвет солнца", Color) = (1,0.82,0.55,1)
    }
    SubShader
    {
        Tags { "Queue"="Background" "RenderType"="Background" "PreviewType"="Skybox" }
        Cull Off
        ZWrite Off
        Pass
        {
            CGPROGRAM
            #pragma vertex vert
            #pragma fragment frag
            #pragma target 3.0
            #include "UnityCG.cginc"
            fixed4 _Top, _Mid, _Haze, _SunColor;
            float4 _SunDir;
            struct v2f { float4 pos : SV_POSITION; float3 d : TEXCOORD0; };
            v2f vert (float4 v : POSITION) { v2f o; o.pos = UnityObjectToClipPos(v); o.d = v.xyz; return o; }

            float hash (float2 p) { p = frac(p * float2(123.34, 345.45)); p += dot(p, p + 34.345); return frac(p.x * p.y); }
            float noise (float2 p)
            {
                float2 i = floor(p), f = frac(p);
                f = f * f * (3 - 2 * f);
                return lerp(lerp(hash(i), hash(i + float2(1,0)), f.x), lerp(hash(i + float2(0,1)), hash(i + 1), f.x), f.y);
            }
            float fbm (float2 p)
            {
                float a = 0.5, s = 0;
                for (int k = 0; k < 5; k++) { s += a * noise(p); p = p * 2.03 + 17.3; a *= 0.5; }
                return s;
            }

            half4 frag (v2f i) : SV_Target
            {
                float3 d = normalize(i.d), sun = normalize(_SunDir.xyz);
                float h = saturate(d.y);
                float sd = saturate(dot(d, sun));
                half3 haze = lerp(_Haze.rgb * half3(0.72, 0.82, 0.98), _Haze.rgb, pow(sd, 1.5));
                half3 c = lerp(haze, _Mid.rgb, smoothstep(0.0, 0.22, h));
                c = lerp(c, _Top.rgb, smoothstep(0.15, 0.75, h));

                if (d.y > 0.01)
                {
                    float2 p = d.xz / (d.y + 0.16) * 1.15 + _Time.y * 0.004;
                    float n = fbm(p * 1.4);
                    float cl = smoothstep(0.46, 0.80, n);
                    float lit = saturate((n - fbm(p * 1.4 + sun.xz * 0.14)) * 3.2 + 0.55);
                    half3 cc = lerp(half3(0.36, 0.39, 0.45), lerp(half3(0.92, 0.90, 0.88), _SunColor.rgb * 1.25, pow(sd, 2)), lit);
                    c = lerp(c, cc, cl * smoothstep(0.01, 0.16, d.y) * 0.88);
                }
                c += _SunColor.rgb * (pow(sd, 9) * 0.22 + pow(sd, 90) * 0.55 + smoothstep(0.99955, 0.9998, sd) * 7);
                c = lerp(c, haze * 0.92, saturate(-d.y * 8));
                return half4(c, 1);
            }
            ENDCG
        }
    }
}
