package cn.palette.studio;

import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.RuntimeShader;
import android.graphics.Shader;

import androidx.annotation.RequiresApi;

/**
 * API 33+ AGSL liquid-glass lens.
 *
 * <p>The optics follow the same broad model as current open-source Android Liquid Glass
 * implementations: a rounded-rect signed-distance field supplies the surface normal, a
 * circular-arc profile bends samples inward near the edge, a very light spectral split keeps
 * the bevel alive, and the same normal drives directional specular light. The centre is a
 * muted, smoked sample of the diffused backdrop; only the narrow bevel uses the crisp copy,
 * so edge compression remains visible without turning every surface into a rainbow bubble.
 * A pressed surface gets a local finger bulge and a restrained internal reflection.</p>
 *
 * <p>The source textures use an explicit screen-to-texture mapping. Nothing relies on a
 * BitmapShader local matrix direction, which avoids the duplicated/striped sampling that
 * occurs when a runtime shader and a bitmap shader disagree about local coordinates.</p>
 */
@RequiresApi(33)
final class GlassLens implements Glass.Lens {
    private static final String AGSL = """
        uniform shader crisp;
        uniform shader diffuse;
        uniform float2 shapeOrigin;
        uniform float2 size;
        uniform float2 textureOffset;
        uniform float2 textureScale;
        uniform float2 textureSize;
        uniform float radius;
        uniform float height;
        uniform float amount;
        uniform float dispersion;
        uniform float saturation;
        uniform float brightness;
        uniform float adaptive;
        uniform float specStrength;
        uniform float press;
        uniform float pixelScale;
        uniform float2 touch;

        float sdRound(float2 p, float2 halfSize, float r) {
            float2 q = abs(p) - (halfSize - float2(r));
            return length(max(q, float2(0.0))) + min(max(q.x, q.y), 0.0) - r;
        }

        float2 gradRound(float2 p, float2 halfSize, float r) {
            float2 q = abs(p) - (halfSize - float2(r));
            if (q.x >= 0.0 || q.y >= 0.0) {
                float2 g = max(q, float2(0.0));
                float l = length(g);
                return l > 0.0001 ? sign(p) * (g / l) : float2(0.0);
            }
            float gx = step(q.y, q.x);
            return sign(p) * float2(gx, 1.0 - gx);
        }

        float2 textureCoord(float2 localCoord) {
            float2 uv = (localCoord + textureOffset) * textureScale;
            return clamp(uv, float2(0.5), max(float2(0.5), textureSize - float2(0.5)));
        }

        half4 sharpAt(float2 localCoord) {
            return crisp.eval(textureCoord(localCoord));
        }

        half4 softAt(float2 localCoord) {
            return diffuse.eval(textureCoord(localCoord));
        }

        half4 main(float2 coord) {
            float2 halfSize = size * 0.5;
            float2 p = coord - shapeOrigin - halfSize;
            float r = min(radius, min(halfSize.x, halfSize.y));
            float sd = sdRound(p, halfSize, r);
            float inside = max(-sd, 0.0);
            float band = max(height, 1.0);
            float u = clamp(inside / band, 0.0, 1.0);

            // Circular-arc bevel profile: 1 at the outer edge, smoothly falling to 0 at
            // the inner edge of the lens band.
            float profile = 1.0 - sqrt(max(0.0, u * (2.0 - u)));
            float2 n = gradRound(p, halfSize, r);
            float pressBoost = 1.0 + 0.48 * press;

            // Sample inward along the surface normal. This compresses the nearby photo
            // into the rim and is what makes the edge read as a thick refracting lens.
            float2 base = coord - n * (amount * profile * pressBoost);

            // A pressed control magnifies slightly around the finger.
            float bulge = 0.0;
            if (press > 0.001) {
                float2 tp = coord - touch;
                float tr = length(tp);
                float sigma = max(min(size.x, size.y) * 0.52, 1.0);
                bulge = press * exp(-dot(tp, tp) / (sigma * sigma * 2.0));
                if (tr > 1.0) {
                    base -= (tp / tr) * (amount * 0.30 * bulge);
                }
            }

            float crispWeight = clamp(max(profile, bulge * 0.58), 0.0, 1.0);
            half4 col;
            if (dispersion > 0.001 && profile > 0.002) {
                // Seven overlapping spectral bands: red bends least, violet bends most.
                float2 spread = (base - coord) * dispersion * profile;
                float3 rgb = float3(0.0);
                float alpha = 0.0;
                for (int b = 0; b < 7; ++b) {
                    float k = (float(b) - 3.0) / 3.0;
                    half4 s = sharpAt(base + spread * k);
                    float wR = max(1.0 - float(b) / 3.0, 0.0) * 0.5;
                    float wG = max(1.0 - abs(float(b) - 3.0) / 3.0, 0.0) * (1.0 / 3.0);
                    float wB = max(1.0 - (6.0 - float(b)) / 3.0, 0.0) * 0.5;
                    rgb += float3(float(s.r) * wR, float(s.g) * wG, float(s.b) * wB);
                    alpha += float(s.a);
                }
                half4 spectral = half4(half3(rgb), half(alpha / 7.0));
                half4 soft = softAt(base);
                col = mix(soft, spectral, half(clamp(profile * 1.08, 0.0, 1.0)));
            } else {
                half4 soft = softAt(base);
                half4 sharp = sharpAt(base);
                // Keep the face hazy and readable, with the crisp scene concentrated in the
                // bevel and under the finger where optical magnification is expected.
                col = mix(soft, sharp, half(crispWeight * 0.64));
            }

            float3 rgb = float3(col.rgb);
            // Frosted body colour is deliberately calmer than the crisp refracted rim;
            // this prevents a saturated photo region from turning a whole sheet neon.
            float bodyLum = dot(rgb, float3(0.2126, 0.7152, 0.0722));
            float edge = clamp(profile + bulge, 0.0, 1.0);
            float bodyDesat = mix(0.42, 0.94, edge);
            rgb = mix(float3(bodyLum), rgb, bodyDesat);
            float lum = dot(rgb, float3(0.2126, 0.7152, 0.0722));

            // Vibrancy pushes muted pixels more than already saturated or bright ones.
            if (saturation <= 1.0) {
                rgb = mix(float3(lum), rgb, saturation);
            } else {
                float satNow = max(rgb.r, max(rgb.g, rgb.b)) - min(rgb.r, min(rgb.g, rgb.b));
                float room = 1.0 - smoothstep(0.2, 0.85, satNow);
                float hl = 1.0 - smoothstep(0.75, 0.98, lum);
                float satAmount = 1.0 + (saturation - 1.0) * mix(0.35, 1.0, room * hl);
                rgb = clamp(mix(float3(lum), rgb, satAmount), float3(0.0), float3(1.0));
            }

            // A neutral charcoal undercoat, stronger over bright backdrop regions, keeps
            // white labels legible while preserving a quiet hint of the photo's colour.
            float lumT = dot(rgb, float3(0.2126, 0.7152, 0.0722));
            float e = smoothstep(0.22, 0.78, lumT);
            float neutralMix = (0.18 + 0.12 * e) * adaptive * mix(1.0, 0.60, edge);
            rgb = mix(rgb, float3(0.055, 0.062, 0.078), clamp(neutralMix, 0.0, 0.62));
            rgb = clamp(rgb * brightness, float3(0.0), float3(1.0));

            // Directional specular from the SDF normal. The key light is top-left; a
            // weaker opposite lobe reads as reflection from the far inner glass wall.
            float2 lightDir = normalize(float2(-0.55, -0.835));
            float facing = dot(n, lightDir);
            float lobeF = pow(max(facing, 0.0), 5.2);
            float lobeB = pow(max(-facing, 0.0), 5.2);
            float bandW = clamp(height * 0.42, 2.4 * pixelScale, 13.0 * pixelScale);
            float glowIn = clamp((inside - pixelScale) / (2.0 * pixelScale), 0.0, 1.0);
            float glow = glowIn * pow(clamp(1.0 - (inside - 3.0 * pixelScale) / bandW, 0.0, 1.0), 1.5);
            float hair = clamp(1.0 - abs(inside - pixelScale) / (1.30 * pixelScale), 0.0, 1.0);
            float spec = (hair * 0.28 * (lobeF + lobeB) + glow * 0.09 * lobeF)
                         * specStrength * (1.0 - 0.24 * press);
            rgb = clamp(rgb + spec, float3(0.0), float3(1.0));

            return half4(half3(rgb), col.a);
        }
    """;

    private final RuntimeShader shader;
    private BitmapShader crispShader;
    private BitmapShader diffuseShader;
    private Bitmap crispBitmap;
    private Bitmap diffuseBitmap;

    private GlassLens(RuntimeShader shader) { this.shader = shader; }

    static GlassLens create() { return new GlassLens(new RuntimeShader(AGSL)); }

    @Override public void bind(Bitmap crisp, Bitmap diffuse, float scaleX, float scaleY,
                               float offsetX, float offsetY) {
        if (crispBitmap != crisp) {
            crispBitmap = crisp;
            crispShader = new BitmapShader(crisp, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
            crispShader.setFilterMode(BitmapShader.FILTER_MODE_LINEAR);
            shader.setInputShader("crisp", crispShader);
        }
        Bitmap soft = diffuse == null ? crisp : diffuse;
        if (diffuseBitmap != soft) {
            diffuseBitmap = soft;
            diffuseShader = new BitmapShader(soft, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP);
            diffuseShader.setFilterMode(BitmapShader.FILTER_MODE_LINEAR);
            shader.setInputShader("diffuse", diffuseShader);
        }
        shader.setFloatUniform("textureOffset", offsetX, offsetY);
        // Both textures are built at the same aspect and aligned to the same backdrop span.
        shader.setFloatUniform("textureScale", scaleX, scaleY);
        shader.setFloatUniform("textureSize", crisp.getWidth(), crisp.getHeight());
    }

    @Override public Shader shader() { return shader; }

    @Override public void set(float shapeX, float shapeY, float w, float h, float radius, float height,
                              float amount, float dispersion, float saturation, float brightness,
                              float adaptive, float specStrength, float press, float pixelScale,
                              float touchX, float touchY) {
        shader.setFloatUniform("shapeOrigin", shapeX, shapeY);
        shader.setFloatUniform("size", w, h);
        shader.setFloatUniform("radius", radius);
        shader.setFloatUniform("height", height);
        shader.setFloatUniform("amount", amount);
        shader.setFloatUniform("dispersion", dispersion);
        shader.setFloatUniform("saturation", saturation);
        shader.setFloatUniform("brightness", brightness);
        shader.setFloatUniform("adaptive", adaptive);
        shader.setFloatUniform("specStrength", specStrength);
        shader.setFloatUniform("press", press);
        shader.setFloatUniform("pixelScale", pixelScale);
        shader.setFloatUniform("touch", touchX, touchY);
    }
}
