package com.mike5321.appletrain.compat;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.client.gui.components.Button;
import com.mike5321.appletrain.client.state.ClientStateCache;
import com.mike5321.appletrain.client.gui.StoryScreen;
import net.minecraft.world.item.component.CustomModelData;
import net.minecraft.world.item.ItemStack;
import net.minecraft.core.component.DataComponents;
import com.mike5321.appletrain.registry.ModItems;
import com.mike5321.appletrain.AppleTrainMod;
import it.unimi.dsi.fastutil.objects.Object2ObjectMaps;
import net.caffeinemc.mods.sodium.client.gl.shader.GlShader;
import net.caffeinemc.mods.sodium.client.gl.shader.ShaderConstants;
import net.caffeinemc.mods.sodium.client.gl.shader.ShaderLoader;
import net.caffeinemc.mods.sodium.client.gl.shader.ShaderType;
import net.caffeinemc.mods.sodium.client.render.chunk.DefaultChunkRenderer;
import net.caffeinemc.mods.sodium.client.render.chunk.shader.DefaultShaderInterface;
import net.irisshaders.iris.gl.blending.AlphaTest;
import net.irisshaders.iris.pipeline.programs.SodiumShader;
import net.irisshaders.iris.pipeline.transform.PatchShaderType;
import net.irisshaders.iris.pipeline.transform.TransformPatcher;
import net.irisshaders.iris.pipeline.transform.transformer.SodiumCoreTransformer;
import net.irisshaders.iris.pipeline.transform.transformer.SodiumTransformer;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.fml.loading.FMLLoader;
import net.neoforged.neoforge.client.event.RenderFrameEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.lwjgl.opengl.GL20C;

import java.util.Map;

/**
 * Opt-in client runtime self-verification triggered only when {@code -Dappletrain.verifyCompat=true}
 * is passed (e.g. {@code ./gradlew runClient -PwithIris=true -PverifyCompat=true}).
 * Forces Mixin transformation on all active scenery/compat target classes, verifies GLSL UBO
 * injection, compiles patched shaders on the live OpenGL context, and shuts down cleanly.
 */
public final class ClientCompatVerifier {
    public static final String VERIFY_PROPERTY = "appletrain.verifyCompat";

    private ClientCompatVerifier() {
    }

    public static void registerIfEnabled() {
        if (Boolean.getBoolean(VERIFY_PROPERTY)) {
            NeoForge.EVENT_BUS.addListener(ClientCompatVerifier::onFrameRendered);
        }
    }

    private static boolean started;

    private static void onFrameRendered(RenderFrameEvent.Post event) {
        Minecraft minecraft = Minecraft.getInstance();
        // FMLClientSetupEvent runs while the initial reload can still mutate TextureManager.
        if (started || !minecraft.isGameLoadFinished() || minecraft.getOverlay() != null) {
            return;
        }
        started = true;
        var modList = FMLLoader.getLoadingModList();
        boolean sodiumLoaded = modList != null && modList.getModFileById("sodium") != null;
        boolean irisLoaded = modList != null && modList.getModFileById("iris") != null;
        boolean voiceChatLoaded = modList != null && modList.getModFileById("voicechat") != null;

        AppleTrainMod.LOGGER.info(
                "[CompatVerify] Starting live client compatibility verification (sodium={}, iris={}, voicechat={})",
                sodiumLoaded, irisLoaded, voiceChatLoaded
        );

        try {
            // Always force vanilla scenery/darkness Mixin target classes
            Class.forName("net.minecraft.client.renderer.LevelRenderer");
            Class.forName("net.minecraft.client.multiplayer.ClientChunkCache");
            Class.forName("net.minecraft.client.multiplayer.ClientPacketListener");
            Class.forName("net.minecraft.client.Options");
            Class.forName("net.minecraft.client.renderer.LightTexture");

            verifyStoryControls();
            verifyHostControls();
            verifyWeaponAnimations();
            if (sodiumLoaded) {
                SodiumVerifier.verify();
            }
            if (sodiumLoaded && irisLoaded) {
                IrisVerifier.verify();
            } else if (IrisHelper.isIrisShaderPackInUse()) {
                throw new AssertionError("IrisHelper.isIrisShaderPackInUse() returned true while Iris is absent");
            }
            if (voiceChatLoaded != VoiceChatCompat.isVoiceChatLoaded()) {
                throw new AssertionError("VoiceChatCompat.isVoiceChatLoaded() mismatch");
            }

            AppleTrainMod.LOGGER.info(
                    "[CompatVerify] PASSED all client compatibility checks (sodium={}, iris={}, voicechat={})!",
                    sodiumLoaded, irisLoaded, voiceChatLoaded
            );
        } catch (Throwable t) {
            AppleTrainMod.LOGGER.error("[CompatVerify] FAILED client compatibility verification!", t);
            throw new IllegalStateException("AppleTrain client compatibility verification failed", t);
        } finally {
            minecraft.stop();
        }
    }

    // Exercise the actual menu widgets on the client, including the non-sequential
    // tab IDs in a four-player rehearsal and the transition to a read-only ending.
    private static void verifyStoryControls() {
        CompoundTag previous = ClientStateCache.story;
        try {
            for (boolean rehearsal : new boolean[]{false, true}) for (boolean scripted : new boolean[]{false,true}) {
                String actionTab = scripted ? "职业行动" : "寻亲行动";
                var card = new CompoundTag();
                var scene = new CompoundTag();
                if (scripted) scene.putString("history", "test");
                scene.putInt("count", 4);
                for (int i = 0; i < 4; i++) scene.putString("label" + i, "action" + i);
                card.put("case", scene);
                card.putBoolean("rehearsal", rehearsal);
                ClientStateCache.story = card;
                var screen = new StoryScreen();
                screen.init(Minecraft.getInstance(), 320, 240);
                var tab = storyButton(screen, actionTab);
                if (!tab.active) throw new AssertionError("Occupation tab unavailable");
                tab.onPress();
                if (!storyButton(screen, rehearsal ? "试演结局" : "故交与行动").active)
                    throw new AssertionError("Cannot navigate from occupation tab");
                for (int i = 0; i < 4; i++) {
                    Button action = storyButton(screen, "action" + i);
                    if (!action.active || action.getY() + action.getHeight() > 240 || action.getX() + action.getWidth() > 320)
                        throw new AssertionError("Action not accessible");
                }
                if (scripted) {
                    storyButton(screen,"往来").onPress();
                    storyButton(screen,"下一页");
                    ClientStateCache.story = card.copy();
                    ClientStateCache.story.putString("question", "test");
                    ClientStateCache.story.putString("slow","stop");
                    ClientStateCache.story.putString("go","go");
                    screen.tick();
                    storyButton(screen,"stop  +1");
                    storyButton(screen,"go  +0");
                }
                ClientStateCache.story = card.copy();
                ClientStateCache.story.putBoolean("finished", true);
                screen.tick();
                storyButton(screen, actionTab).onPress();
                if (screen.children().size() != (rehearsal ? 3 : 4) + (scripted ? 1 : 0)) throw new AssertionError("Post-game action visible");
            }
            var card=new CompoundTag();
            var wallet=new CompoundTag();
            var scene=new CompoundTag();
            scene.putString("history","往来");
            card.put("case",scene);
            wallet.putInt("coins",12);
            wallet.putString("lots","渡船船契×1");
            card.put("wallet",wallet);
            ClientStateCache.story=card;
            var screen=new StoryScreen(true);
            screen.init(Minecraft.getInstance(),320,240);
            storyButton(screen,"按账本补领");
            if (storyButton(screen,"转 3 枚").active) throw new AssertionError("No target for transfer");
            storyButton(screen,"职业行动").onPress();
            ClientStateCache.story=card.copy();
            var preview=ClientStateCache.story.getCompound("wallet");
            preview.putString("bill","test");
            preview.putString("confirm","送交对方确认");
            screen.tick();
            storyButton(screen,"送交对方确认");
            storyButton(screen,"取消或拒绝");
            ClientStateCache.story=card.copy();
            screen.tick();
            if (storyButton(screen,"职业行动").active) throw new AssertionError("No return to story");
            var directory=new net.minecraft.nbt.ListTag();
            for (int i=1;i<=39;i++) {
                var row=new CompoundTag();
                row.putInt("id",i);
                row.putInt("room",i);
                row.putString("job","乘客"+i);
                directory.add(row);
            }
            card.put("directory",directory);
            ClientStateCache.story=card.copy();
            screen.tick();
            storyButton(screen,"寻人").onPress();
            storyButton(screen,"约见");
            storyButton(screen,"下一页").onPress();
            if (!storyButton(screen,"上一页").active) throw new AssertionError("No directory paging");
            var search=screen.children().stream().filter(net.minecraft.client.gui.components.EditBox.class::isInstance)
                    .map(net.minecraft.client.gui.components.EditBox.class::cast).findFirst().orElseThrow();
            search.setValue("39");
            screen.tick();
            ClientStateCache.story=card.copy();
            ClientStateCache.story.putString("question","test");
            screen.tick();
            storyButton(screen,"表决中");
            if (storyButton(screen,"下一页").active) throw new AssertionError("Room filter");
            storyButton(screen,"约见");
            var invites=new net.minecraft.nbt.ListTag();
            var row=new CompoundTag();
            row.putBoolean("incoming",true);
            row.putString("kind","见证");
            invites.add(row);
            card.put("invites",invites);
            ClientStateCache.story=card.copy();
            screen.tick();
            storyButton(screen,"提醒1").onPress();
            storyButton(screen,"确认见证");
            storyButton(screen,"婉拒");
            // Verify embedded backpack character-card and 03 wallet layouts fit cleanly below top nav at multiple GUI sizes.
            var client=Minecraft.getInstance();
            for (int[] size : new int[][]{{320, 240}, {427, 240}, {640, 360}, {960, 540}}) {
                int[] b = com.mike5321.appletrain.client.screen.PassengerScreen.storyBounds(size[0], size[1]);
                if (b[0] < 0 || b[1] <= 0 || b[2] <= 0 || b[0] + b[2] > size[0] || b[3] > size[1] || b[3] <= b[1]) {
                    throw new AssertionError("Invalid embedded story bounds for " + size[0] + "x" + size[1]);
                }
                var widgets = new java.util.ArrayList<net.minecraft.client.gui.components.AbstractWidget>();
                var panel = new com.mike5321.appletrain.client.gui.StoryPanel();
                panel.setOpenWalletCallback(() -> {});
                panel.init(client, client.font, b[0], b[1], b[2], b[3], widgets::add, () -> {}, () -> {}, true);
                if (widgets.isEmpty()) throw new AssertionError("Embedded story panel produced no widgets");
                for (var widget : widgets) {
                    if (widget.getX() < 0 || widget.getY() < b[1]
                            || widget.getX() + widget.getWidth() > size[0]
                            || widget.getY() + widget.getHeight() > size[1]) {
                        throw new AssertionError("Embedded story widget out of bounds at " + size[0] + "x" + size[1]);
                    }
                }
                var walletWidgets = new java.util.ArrayList<net.minecraft.client.gui.components.AbstractWidget>();
                var walletPanel = new com.mike5321.appletrain.client.gui.WalletPanel();
                walletPanel.init(client, client.font, b[0], b[1], b[2], b[3], walletWidgets::add, () -> {});
                if (walletWidgets.isEmpty()) throw new AssertionError("Embedded wallet panel produced no widgets");
                for (var widget : walletWidgets) {
                    if (widget.getX() < b[0] || widget.getY() < b[1]
                            || widget.getX() + widget.getWidth() > b[0] + b[2]
                            || widget.getY() + widget.getHeight() > b[3]) {
                        throw new AssertionError("Embedded wallet widget out of bounds at " + size[0] + "x" + size[1]);
                    }
                }
            }
            var billCard = card.copy();
            billCard.getCompound("wallet").putString("bill", "verify-bill");
            billCard.getCompound("wallet").putString("confirm", "确认收付");
            billCard.getCompound("wallet").putInt("after", 8);
            ClientStateCache.story = billCard;
            int[] billBounds = com.mike5321.appletrain.client.screen.PassengerScreen.storyBounds(640, 360);
            var billWidgets = new java.util.ArrayList<net.minecraft.client.gui.components.AbstractWidget>();
            new com.mike5321.appletrain.client.gui.WalletPanel().init(client, client.font,
                    billBounds[0], billBounds[1], billBounds[2], billBounds[3], billWidgets::add, () -> {});
            if (billWidgets.size() != 2) throw new AssertionError("Expected confirm and cancel buttons on wallet bill view");
            if (!"待签".equals(com.mike5321.appletrain.client.gui.WalletPanel.navBadge(billCard))) {
                throw new AssertionError("Expected pending bill nav badge on page 03");
            }
            var counterBill = new CompoundTag();
            counterBill.putString("bill", "counter-1");
            if (StoryScreen.isFaceToFaceBill(counterBill)) {
                throw new AssertionError("Station counter bill must not show Hold-F HUD prefix");
            }
            for (String flag : new String[]{"pureGift", "p2pTrade", "gift"}) {
                var f2fBill = new CompoundTag();
                f2fBill.putString("bill", "f2f-" + flag);
                f2fBill.putBoolean(flag, true);
                if (!StoryScreen.isFaceToFaceBill(f2fBill)) {
                    throw new AssertionError("Face-to-face bill flag " + flag + " must show Hold-F HUD prefix");
                }
            }
            var findInvite = new CompoundTag();
            findInvite.putString("kind", "寻人");
            if (StoryScreen.isFaceToFaceInvite(findInvite)) {
                throw new AssertionError("Remote locate invite must keep G prefix");
            }
            for (String kind : new String[]{"见证", "案外见证", "抢修"}) {
                var f2fInvite = new CompoundTag();
                f2fInvite.putString("kind", kind);
                if (!StoryScreen.isFaceToFaceInvite(f2fInvite)) {
                    throw new AssertionError("Face-to-face invite " + kind + " must show Hold-F / G prefix");
                }
            }
            var f2fGuideCard = new CompoundTag();
            var f2fScene = new CompoundTag();
            f2fScene.putString("history", "test");
            f2fScene.putInt("count", 2);
            f2fScene.putString("label0", "◇ 交易项");
            f2fScene.putBoolean("trade0", true);
            f2fScene.putString("tradePeer0", "船匠");
            f2fScene.putString("label1", "◇ 交物项");
            f2fScene.putBoolean("gift1", true);
            f2fScene.putString("giftPeer1", "裁缝");
            f2fGuideCard.put("case", f2fScene);
            ClientStateCache.story = f2fGuideCard;
            var guideScreen = new StoryScreen();
            guideScreen.init(client, 320, 240);
            storyButton(guideScreen, "职业行动").onPress();
            String holdKey = ClientStateCache.REVIVE_KEY.getTranslatedKeyMessage().getString();
            storyButton(guideScreen, "◇ 交易项（长按" + holdKey + "）").onPress();
            storyButton(guideScreen, "◇ 交物项（长按" + holdKey + "）").onPress();
            var missing=client.getModelManager().getMissingModel();
            for (int model=0;model<=55;model++) {
                var stack=new ItemStack(model==0 ? ModItems.STORY_PURSE.get() : ModItems.STORY_PROP.get());
                if (model>0) stack.set(DataComponents.CUSTOM_MODEL_DATA,new CustomModelData(model));
                var baked=client.getItemRenderer().getModel(stack,null,null,0);
                if (baked==missing || baked.isCustomRenderer()) throw new AssertionError("Invalid cargo model "+model);
            }
            AppleTrainMod.LOGGER.info("[CompatVerify] Story controls passed (journey, rehearsal, occupation actions, history, polls, wallet, trade, contacts, invitations, embedded backpack & 03 wallet panels)");
        } finally {
            ClientStateCache.story = previous;
        }
    }

    private static void verifyHostControls() {
        var client=Minecraft.getInstance();
        var book=client.getItemRenderer().getModel(new ItemStack(ModItems.HOST_BOOK.get()),null,null,0);
        if (book==client.getModelManager().getMissingModel()) throw new AssertionError("Missing handbook");
        var screen=new com.mike5321.appletrain.client.gui.HostScreen();
        screen.init(client,320,240);
        var lobby=new CompoundTag();
        lobby.putBoolean("lobby",true);
        lobby.putInt("ready",4);
        screen.update(lobby);
        storyButton(screen,"试演 A01").onPress();
        storyButton(screen,"确认开局");
        lobby=lobby.copy(); // Decode the next reply into its own tag.
        lobby.putLong("revision",1);
        screen.update(lobby);
        if (storyButton(screen,"正式发车 · A").active) throw new AssertionError("Four cannot start a formal game");
        var report=new CompoundTag();
        var rows=new net.minecraft.nbt.ListTag();
        for (int i=1;i<=40;i++) {
            var r=new CompoundTag();
            r.putInt("id",i);
            r.putString("case","B"+(1+(i-1)%12));
            r.putString("player","P"+i);
            r.putString("job","职业");
            r.putString("scene","案件");
            r.putBoolean("offline",i==2);
            rows.add(r);
        }
        report.put("rows",rows);
        screen.update(report);
        storyButton(screen,"案件总览 12");
        storyButton(screen,"下一页").onPress();
        storyButton(screen,"B12  案件").onPress();
        storyButton(screen,"B12  职业 P12").onPress();
        storyButton(screen,"提醒本人");
        storyButton(screen,"需关注 1").onPress();
        storyButton(screen,"B2  职业 P2").onPress();
        if (storyButton(screen,"乘客离线").active) throw new AssertionError("Offline reminder");
        storyButton(screen,"全部乘客 40").onPress();
        for (var item:screen.children()) if (item instanceof Button b &&
                (b.getX()<0 || b.getY()<0 || b.getRight()>320 || b.getBottom()>240)) throw new AssertionError("Host layout");
        AppleTrainMod.LOGGER.info("[CompatVerify] Host handbook, launch confirmation, paging, case detail and reminders passed");
    }

    private static void verifyWeaponAnimations() throws ClassNotFoundException {
        Class.forName("net.minecraft.client.renderer.ItemInHandRenderer");
        Class.forName("net.minecraft.client.model.HumanoidModel");
        Class.forName("net.minecraft.client.model.PlayerModel");

        ItemStack knife = new ItemStack(ModItems.KNIFE.get());
        if (knife.getUseAnimation() != net.minecraft.world.item.UseAnim.NONE) {
            throw new AssertionError("Expected KnifeItem UseAnim.NONE, got " + knife.getUseAnimation());
        }
        var defaultExt = net.neoforged.neoforge.client.extensions.common.IClientItemExtensions.DEFAULT;
        for (ItemStack stack : new ItemStack[]{
                new ItemStack(ModItems.REVOLVER.get()),
                new ItemStack(ModItems.DERRINGER.get()),
                knife
        }) {
            if (net.neoforged.neoforge.client.extensions.common.IClientItemExtensions.of(stack) == defaultExt) {
                throw new AssertionError("Missing custom IClientItemExtensions for " + stack.getItem());
            }
        }
        float peak = com.mike5321.appletrain.client.weapon.WeaponAnimationController.evaluateRecoilEnvelope(0.12F);
        if (peak < 0.95F || com.mike5321.appletrain.client.weapon.WeaponAnimationController.evaluateRecoilEnvelope(1.0F) != 0.0F) {
            throw new AssertionError("Invalid gun recoil envelope curve");
        }
        AppleTrainMod.LOGGER.info("[CompatVerify] Weapon 1P/3P recoil & close-quarters knife extensions verified.");
    }

    private static Button storyButton(net.minecraft.client.gui.screens.Screen screen, String label) {
        return screen.children().stream().filter(Button.class::isInstance).map(Button.class::cast)
                .filter(b -> label.equals(b.getMessage().getString())).findFirst()
                .orElseThrow(() -> new AssertionError("Missing button: "+label));
    }

    private static void compileGlVertexShader(String label, String glslSource) {
        int shaderId = GL20C.glCreateShader(GL20C.GL_VERTEX_SHADER);
        try {
            GL20C.glShaderSource(shaderId, glslSource);
            GL20C.glCompileShader(shaderId);
            if (GL20C.glGetShaderi(shaderId, GL20C.GL_COMPILE_STATUS) != GL20C.GL_TRUE) {
                String log = GL20C.glGetShaderInfoLog(shaderId);
                throw new AssertionError("OpenGL failed to compile " + label + " vertex shader:\n" + log + "\n--- SOURCE ---\n" + glslSource);
            }
        } finally {
            GL20C.glDeleteShader(shaderId);
        }
    }

    private static final class SodiumVerifier {
        private static void verify() throws ClassNotFoundException {
            // Force-load all 5 Sodium mixin target classes so Mixin verifies every injection/local/field target
            Class<?>[] targets = {
                    DefaultChunkRenderer.class,
                    DefaultShaderInterface.class,
                    ShaderLoader.class,
                    Class.forName("net.caffeinemc.mods.sodium.client.render.chunk.occlusion.OcclusionCuller"),
                    Class.forName("net.caffeinemc.mods.sodium.client.render.chunk.RenderSectionManager")
            };
            for (Class<?> target : targets) {
                if (target == null) {
                    throw new AssertionError("Null target class");
                }
                boolean hasAppleTrainMember = false;
                for (var method : target.getDeclaredMethods()) {
                    if (method.getName().contains("appletrain$") || method.getName().contains("handler$")) {
                        hasAppleTrainMember = true;
                        break;
                    }
                }
                if (!hasAppleTrainMember) {
                    throw new AssertionError("Expected AppleTrain Mixin members on " + target.getName());
                }
            }

            if (!SodiumShaderInterface.class.isAssignableFrom(DefaultShaderInterface.class)) {
                throw new AssertionError("DefaultShaderInterface does not implement SodiumShaderInterface");
            }

            ResourceLocation vshId = ResourceLocation.fromNamespaceAndPath("sodium", "blocks/block_layer_opaque.vsh");
            String source = ShaderLoader.getShaderSource(vshId);
            if (!source.contains(SodiumSceneryHelper.UBO_BLOCK_NAME)
                    || !source.contains(SodiumSceneryHelper.GLSL_SODIUM_OFFSET_STMT.trim())) {
                throw new AssertionError("ShaderLoaderMixin failed to inject ubo_SectionOffsets into block_layer_opaque.vsh");
            }

            // Compile the real Sodium terrain vertex shader on the live OpenGL context
            ShaderConstants.Builder constantsBuilder = ShaderConstants.builder();
            constantsBuilder.add("USE_VERTEX_COMPRESSION");
            constantsBuilder.add("USE_FOG");
            ShaderConstants constants = constantsBuilder.build();
            GlShader compiled = ShaderLoader.loadShader(ShaderType.VERTEX, vshId, constants);
            compiled.delete();

            var modList = FMLLoader.getLoadingModList();
            var sodiumMod = modList != null ? modList.getModFileById("sodium") : null;
            String sodiumVer = sodiumMod != null ? sodiumMod.versionString() : "unknown";
            AppleTrainMod.LOGGER.info("[CompatVerify] Sodium {} Mixins (3/3) and GLSL UBO vertex shader compilation verified.", sodiumVer);
        }
    }

    private static final class IrisVerifier {
        private static final String SAMPLE_COMPAT_VSH = """
                #version 120
                void main() {
                    gl_Position = gl_ModelViewProjectionMatrix * gl_Vertex;
                }
                """;

        private static final String SAMPLE_CORE_VSH = """
                #version 330 core
                in vec3 vaPosition;
                uniform mat4 modelViewMatrix;
                uniform mat4 projectionMatrix;
                uniform vec3 chunkOffset;
                void main() {
                    gl_Position = projectionMatrix * modelViewMatrix * vec4(vaPosition + chunkOffset, 1.0);
                }
                """;

        private static final String SAMPLE_FSH = """
                #version 120
                void main() {
                    gl_FragData[0] = vec4(1.0);
                }
                """;

        private static final String SAMPLE_CORE_FSH = """
                #version 330 core
                out vec4 fragColor;
                void main() {
                    fragColor = vec4(1.0);
                }
                """;

        private static void verify() {
            // Force-load Iris mixin targets so Mixin verifies SodiumShaderMixin and SodiumTransformerMixin
            Class<?>[] targets = {
                    SodiumShader.class,
                    SodiumTransformer.class,
                    SodiumCoreTransformer.class
            };
            for (Class<?> target : targets) {
                if (target == null) {
                    throw new AssertionError("Null Iris target class");
                }
            }

            if (!SodiumShaderInterface.class.isAssignableFrom(SodiumShader.class)) {
                throw new AssertionError("Iris SodiumShader does not implement SodiumShaderInterface");
            }

            // 1. Verify Iris compatibility-profile shader pack transformation & live OpenGL compilation
            Map<PatchShaderType, String> compatPatched = TransformPatcher.patchSodium(
                    "appletrain_verify_compat",
                    SAMPLE_COMPAT_VSH,
                    null,
                    null,
                    null,
                    SAMPLE_FSH,
                    AlphaTest.ALWAYS,
                    Object2ObjectMaps.emptyMap()
            );
            verifyTransformedIrisVertex("Iris compat-profile", compatPatched.get(PatchShaderType.VERTEX));

            // 2. Verify Iris core-profile shader pack transformation & live OpenGL compilation
            Map<PatchShaderType, String> corePatched = TransformPatcher.patchSodium(
                    "appletrain_verify_core",
                    SAMPLE_CORE_VSH,
                    null,
                    null,
                    null,
                    SAMPLE_CORE_FSH,
                    AlphaTest.ALWAYS,
                    Object2ObjectMaps.emptyMap()
            );
            verifyTransformedIrisVertex("Iris core-profile", corePatched.get(PatchShaderType.VERTEX));

            AppleTrainMod.LOGGER.info("[CompatVerify] Iris 1.8.x Mixins (2/2) and both compat + core GLSL AST UBO compilation verified.");
        }

        private static void verifyTransformedIrisVertex(String label, String glsl) {
            if (glsl == null || !glsl.contains(SodiumSceneryHelper.UBO_BLOCK_NAME) || !glsl.contains("u_AppleTrainOffsets")) {
                throw new AssertionError(label + " vertex shader missing ubo_SectionOffsets injection:\n" + glsl);
            }
            compileGlVertexShader(label, glsl);
        }
    }
}
