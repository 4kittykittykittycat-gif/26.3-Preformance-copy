package incari.client.mission;

/**
 * The far soldiers' shader ({@link Throng}): one still model of a soldier, posed for each of them on the
 * graphics card from eight numbers, as the game's own player model walks, guards and falls. Registered
 * with the game's shaders (ShaderManager) and translated for the browser with them (tools/shaders).
 */
public final class ThrongShader {

    public static final String NAME = "core/incari_throng";
    /** Soldiers a draw: the least room every WebGL2 browser gives one block of numbers. */
    public static final int EACH = 512;

    private ThrongShader() {}

    public static final String VERTEX = """
            #version 330
            #extension GL_ARB_separate_shader_objects : require

            #include <minecraft:light.glsl>
            #include <minecraft:fog.glsl>
            #include <minecraft:dynamictransforms.glsl>
            #include <minecraft:projection.glsl>
            #include <minecraft:sample_lightmap.glsl>

            layout(location = 0) in vec3 Position;
            layout(location = 1) in vec4 Color;
            layout(location = 2) in vec2 UV0;
            layout(location = 3) in ivec2 UV1;
            layout(location = 4) in ivec2 UV2;
            layout(location = 5) in vec3 Normal;

            uniform sampler2D Sampler2;

            layout(std140) uniform ThrongMen {
                vec4 Men[1024];
            };

            layout(location = 0) out float sphericalVertexDistance;
            layout(location = 1) out float cylindricalVertexDistance;
            layout(location = 2) out vec4 vertexColor;
            layout(location = 3) out vec2 texCoord0;
            layout(location = 4) out float hurt;

            vec3 turnX(vec3 p, float a) {
                float c = cos(a), s = sin(a);
                return vec3(p.x, p.y * c - p.z * s, p.y * s + p.z * c);
            }

            vec3 turnY(vec3 p, float a) {
                float c = cos(a), s = sin(a);
                return vec3(p.x * c + p.z * s, p.y, -p.x * s + p.z * c);
            }

            vec3 turnZ(vec3 p, float a) {
                float c = cos(a), s = sin(a);
                return vec3(p.x * c - p.y * s, p.x * s + p.y * c, p.z);
            }

            void main() {
                vec4 place = Men[gl_InstanceIndex * 2];
                vec4 state = Men[gl_InstanceIndex * 2 + 1];
                int part = UV1.x;
                int flags = int(state.z + 0.5);
                int skin = flags & 255;
                bool low = (flags & 2048) != 0;
                bool guard = (flags & 256) != 0;
                float swing = cos(state.x) * state.y;
                float pitch = 0.0, turn = 0.0;
                vec3 joint = vec3(0.0);
                if (part == 2 || part == 6) {
                    joint = vec3(-5.0, 2.0, 0.0) / 16.0;
                    pitch = -swing * 0.5 - 0.314;
                } else if (part == 3) {
                    joint = vec3(5.0, 2.0, 0.0) / 16.0;
                    pitch = guard ? swing * 0.5 - 0.942 : swing * 0.5 - 0.314;
                    turn = guard ? 0.5236 : 0.0;
                } else if (part == 4) {
                    joint = vec3(-1.9, 12.0, 0.0) / 16.0;
                    pitch = swing * 1.4;
                } else if (part == 5) {
                    joint = vec3(1.9, 12.0, 0.0) / 16.0;
                    pitch = -swing * 1.4;
                } else if (part == 7) {
                    joint = guard ? vec3(2.0, 9.0, -10.0) / 16.0 : vec3(8.6, 9.5, -2.0) / 16.0;
                    turn = guard ? 0.25 : -1.5708;
                }
                if (low) {
                    // On his knees, as the game has it: bent over, his legs behind him.
                    joint += part == 0 ? vec3(0.0, 4.2, 0.0) / 16.0 : part == 4 || part == 5 ? vec3(0.0, 0.2, 4.0) / 16.0 : vec3(0.0, 3.2, 0.0) / 16.0;
                    pitch += part == 1 ? 0.5 : part == 2 || part == 3 || part == 6 ? 0.4 : 0.0;
                }
                bool gone = (part >= 6 && (flags & 512) != 0);
                vec3 p = turnY(turnX(gone ? vec3(0.0) : Position, pitch), turn) + joint;
                vec3 n = turnY(turnX(Normal, pitch), turn);
                // Out of the model's own upside-down space, and lying down as he dies.
                p = vec3(-p.x, 1.501 - p.y, p.z) * 0.9375;
                n = vec3(-n.x, -n.y, n.z);
                p = turnZ(p, state.w * 1.5708);
                n = turnZ(n, state.w * 1.5708);
                p = turnY(p, 3.14159265 - place.w) + place.xyz;
                n = turnY(n, 3.14159265 - place.w);

                gl_Position = ProjMat * ModelViewMat * vec4(p, 1.0);
                sphericalVertexDistance = fog_spherical_distance(p);
                cylindricalVertexDistance = fog_cylindrical_distance(p);
                vertexColor = minecraft_mix_light(Light0_Direction, Light1_Direction, n, Color) * sample_lightmap(Sampler2, UV2);
                int tile = part < 6 ? skin : (skin & 128) + 120;
                texCoord0 = (vec2(float(tile % 16), float(tile / 16)) + UV0) / vec2(16.0, 16.0);
                hurt = state.w > 0.0 ? 0.3 : 0.0;
            }
            """;

    public static final String FRAGMENT = """
            #version 330
            #extension GL_ARB_separate_shader_objects : require

            #include <minecraft:fog.glsl>
            #include <minecraft:dynamictransforms.glsl>

            uniform sampler2D Sampler0;

            layout(location = 0) in float sphericalVertexDistance;
            layout(location = 1) in float cylindricalVertexDistance;
            layout(location = 2) in vec4 vertexColor;
            layout(location = 3) in vec2 texCoord0;
            layout(location = 4) in float hurt;

            layout(location = 0) out vec4 fragColor;

            void main() {
                vec4 color = texture(Sampler0, texCoord0);
                if (color.a < 0.5) {
                    discard;
                }
                color.rgb = mix(color.rgb, vec3(1.0, 0.0, 0.0), hurt);
                color = vec4(color.rgb * vertexColor.rgb, 1.0) * ColorModulator;
                fragColor = apply_fog(color, sphericalVertexDistance, cylindricalVertexDistance, FogEnvironmentalStart, FogEnvironmentalEnd, FogRenderDistanceStart, FogRenderDistanceEnd, FogColor);
            }
            """;

    // The land's true faces ({@link RealView}): each quad repeats its block's own picture from the game's sheet.

    public static final String LAND = "core/incari_land";

    public static final String LAND_VERTEX = """
            #version 330
            #extension GL_ARB_separate_shader_objects : require

            #include <minecraft:fog.glsl>
            #include <minecraft:dynamictransforms.glsl>
            #include <minecraft:projection.glsl>

            layout(location = 0) in vec3 Position;
            layout(location = 1) in vec4 Color;
            layout(location = 2) in vec2 UV0;
            layout(location = 3) in ivec2 UV2;

            layout(location = 0) out float sphericalVertexDistance;
            layout(location = 1) out float cylindricalVertexDistance;
            layout(location = 2) out vec4 vertexColor;
            layout(location = 3) out vec2 blocks;
            layout(location = 4) flat out vec2 picture;

            void main() {
                gl_Position = ProjMat * ModelViewMat * vec4(Position, 1.0);
                vec3 pos = Position + ModelOffset;
                sphericalVertexDistance = fog_spherical_distance(pos);
                cylindricalVertexDistance = fog_cylindrical_distance(pos);
                vertexColor = Color;
                blocks = UV0;
                picture = vec2(UV2);
            }
            """;

    /** The same for whole blocks' faces, whose pictures have no holes. */
    public static final String WHOLE = "core/incari_land_whole";

    public static final String LAND_FRAGMENT = """
            #version 330
            #extension GL_ARB_separate_shader_objects : require

            #include <minecraft:fog.glsl>
            #include <minecraft:dynamictransforms.glsl>
            #include <minecraft:texture_sampling.glsl>

            uniform sampler2D Sampler0;

            layout(location = 0) in float sphericalVertexDistance;
            layout(location = 1) in float cylindricalVertexDistance;
            layout(location = 2) in vec4 vertexColor;
            layout(location = 3) in vec2 blocks;
            layout(location = 4) flat in vec2 picture;

            layout(location = 0) out vec4 fragColor;

            void main() {
                vec2 one = 1.0 / vec2(textureSize(Sampler0, 0));
                vec2 du = dFdx(blocks) * 16.0 * one;
                vec2 dv = dFdy(blocks) * 16.0 * one;
                vec2 uv = (picture + clamp(fract(blocks) * 16.0, 0.02, 15.98)) * one;
                vec4 color = sampleNearest(Sampler0, uv, one, du, dv, max(sqrt(du * du + dv * dv), vec2(0.0000001)));
                if (vertexColor.a < 0.9 && color.a < 0.5) {
                    discard;
                }
                color = vec4(color.rgb * vertexColor.rgb, 1.0) * ColorModulator;
                fragColor = apply_fog(color, sphericalVertexDistance, cylindricalVertexDistance, FogEnvironmentalStart, FogEnvironmentalEnd, FogRenderDistanceStart, FogRenderDistanceEnd, FogColor);
            }
            """;

    public static final String WHOLE_FRAGMENT = LAND_FRAGMENT.replace("if (vertexColor.a < 0.9 && color.a < 0.5) {\n        discard;\n    }", "");
}
