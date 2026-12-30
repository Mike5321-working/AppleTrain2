package com.mike5321.appletrain.early;

import joptsimple.OptionParser;
import joptsimple.OptionSet;
import net.neoforged.fml.loading.FMLConfig;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.fml.loading.ImmediateWindowHandler;
import net.neoforged.fml.loading.progress.ProgressMeter;
import net.neoforged.fml.loading.progress.StartupNotificationManager;
import net.neoforged.neoforgespi.earlywindow.ImmediateWindowProvider;
import org.lwjgl.PointerBuffer;
import org.lwjgl.glfw.GLFW;
import org.lwjgl.glfw.GLFWFramebufferSizeCallback;
import org.lwjgl.glfw.GLFWImage;
import org.lwjgl.glfw.GLFWVidMode;
import org.lwjgl.glfw.GLFWWindowPosCallback;
import org.lwjgl.glfw.GLFWWindowSizeCallback;
import org.lwjgl.opengl.GL;
import org.lwjgl.opengl.GL32C;
import org.lwjgl.opengl.GLCapabilities;
import org.lwjgl.stb.STBImage;
import org.lwjgl.system.MemoryStack;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.util.tinyfd.TinyFileDialogs;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.nio.ByteBuffer;
import java.nio.FloatBuffer;
import java.nio.IntBuffer;
import java.util.List;
import java.util.Optional;
import java.util.StringJoiner;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.IntConsumer;
import java.util.function.IntSupplier;
import java.util.function.LongSupplier;
import java.util.function.Supplier;

/**
 * Exclusive AppleTrain {@link ImmediateWindowProvider}.
 * <p>
 * Opens the GLFW window directly onto AppleTrain's black animated startup screen (skipping
 * NeoForge's default loading display completely), renders at native framebuffer resolution using
 * OpenGL 3.2 Core Profile shaders (compatible across Windows, Linux, and macOS), and hands off
 * seamlessly to {@code AppleTrainLoadingOverlay} on the exact same animation clock and GPU atlas.
 */
public final class AppleTrainEarlyWindow implements ImmediateWindowProvider {
    public static final String NAME = "appletrain";
    public static final float EARLY_PROGRESS_CAP = 0.35f;

    private static final Logger LOGGER = LoggerFactory.getLogger("AppleTrainEarlyDisplay");
    private static final long MIN_FRAME_TIME_NS = TimeUnit.MILLISECONDS.toNanos(12);
    private static final int FLOATS_PER_VERTEX = 8; // x, y, u, v, r, g, b, a
    private static final int INITIAL_QUAD_CAPACITY = 64;

    private static final int[][] GL_VERSIONS = {
            {4, 6}, {4, 5}, {4, 4}, {4, 3}, {4, 2}, {4, 1}, {4, 0}, {3, 3}, {3, 2}
    };

    private static final String VERTEX_SHADER = """
            #version 150 core
            in vec2 aPos;
            in vec2 aUv;
            in vec4 aColor;
            uniform vec2 uScreenSize;
            out vec2 vUv;
            out vec4 vColor;
            void main() {
                vUv = aUv;
                vColor = aColor;
                gl_Position = vec4((aPos / uScreenSize) * 2.0 - 1.0, 0.0, 1.0);
            }
            """;

    private static final String FRAGMENT_SHADER = """
            #version 150 core
            uniform sampler2D uTex;
            in vec2 vUv;
            in vec4 vColor;
            out vec4 fragColor;
            void main() {
                fragColor = texture(uTex, vUv) * vColor;
            }
            """;

    private final Semaphore renderLock = new Semaphore(1);
    private final AtomicBoolean closed = new AtomicBoolean(false);

    private StartupScene scene;
    private ScheduledExecutorService renderScheduler;
    private ScheduledFuture<?> initializationFuture;
    private volatile ScheduledFuture<?> windowTick;
    private volatile Runnable repaintTick = () -> {};

    private long window;
    private volatile int winWidth;
    private volatile int winHeight;
    private volatile int winX;
    private volatile int winY;
    private volatile int fbWidth;
    private volatile int fbHeight;
    private boolean maximized;
    private String glVersion = "3.2";

    private int shaderProgram;
    private int screenSizeUniform = -1;
    private int vao;
    private int vbo;
    private int vboByteCapacity;
    private volatile int atlasTexture;
    private GLCapabilities renderThreadCaps;
    private FloatBuffer vertexBuffer;
    private int vertexFloatsWritten;
    private long nextFrameTime;

    private volatile float earlyStageFloor = 0.04f;
    private float earlyProgress = 0.04f;
    private volatile boolean handedOff;

    private Method overlayFactory;
    private boolean overlayFallbackNoViz;

    public AppleTrainEarlyWindow() {
        // Keep constructor completely free of LWJGL/GLFW references so dedicated servers stay headless.
    }

    @Override
    public String name() {
        return NAME;
    }

    @Override
    public Runnable initialize(String[] arguments) {
        AppleTrainGraphicsBootstrapper.restorePreviousProviderIfSwitched();

        OptionParser parser = new OptionParser();
        var mcVersionOpt = parser.accepts("fml.mcVersion").withRequiredArg().ofType(String.class);
        var widthOpt = parser.accepts("width").withRequiredArg().ofType(Integer.class)
                .defaultsTo(FMLConfig.getIntConfigValue(FMLConfig.ConfigValue.EARLY_WINDOW_WIDTH));
        var heightOpt = parser.accepts("height").withRequiredArg().ofType(Integer.class)
                .defaultsTo(FMLConfig.getIntConfigValue(FMLConfig.ConfigValue.EARLY_WINDOW_HEIGHT));
        var maximizedOpt = parser.accepts("earlywindow.maximized");
        parser.allowsUnrecognizedOptions();
        OptionSet parsed = parser.parse(arguments);

        this.winWidth = parsed.valueOf(widthOpt);
        this.winHeight = parsed.valueOf(heightOpt);
        FMLConfig.updateConfig(FMLConfig.ConfigValue.EARLY_WINDOW_WIDTH, this.winWidth);
        FMLConfig.updateConfig(FMLConfig.ConfigValue.EARLY_WINDOW_HEIGHT, this.winHeight);
        this.maximized = parsed.has(maximizedOpt)
                || FMLConfig.getBoolConfigValue(FMLConfig.ConfigValue.EARLY_WINDOW_MAXIMIZED);

        float masterVolume = StartupScene.readMasterVolume(FMLPaths.GAMEDIR.get());
        this.scene = new StartupScene(masterVolume);

        this.renderScheduler = Executors.newSingleThreadScheduledExecutor(runnable -> {
            Thread thread = Executors.defaultThreadFactory().newThread(runnable);
            thread.setName("AppleTrain early display");
            thread.setDaemon(true);
            return thread;
        });

        initWindow(parsed.valueOf(mcVersionOpt));
        this.initializationFuture = this.renderScheduler.schedule(this::initRender, 1L, TimeUnit.MILLISECONDS);
        return this::periodicTick;
    }

    private void initWindow(String mcVersion) {
        long initStart = System.nanoTime();
        if (!GLFW.glfwInit()) {
            crash("We are unable to continue because GLFW failed to initialize.");
            throw new IllegalStateException("Unable to initialize GLFW");
        }
        double initSeconds = (System.nanoTime() - initStart) / 1.0e9;
        if (initSeconds > 1.0) {
            LOGGER.warn("glfwInit took {} seconds to start.", initSeconds);
        }
        handleLastGLFWError((code, desc) ->
                LOGGER.debug("Suppressing pre-init GLFW error: [0x{}]{}", Integer.toHexString(code), desc));

        GLFW.glfwDefaultWindowHints();
        GLFW.glfwWindowHint(GLFW.GLFW_CLIENT_API, GLFW.GLFW_OPENGL_API);
        GLFW.glfwWindowHint(GLFW.GLFW_CONTEXT_CREATION_API, GLFW.GLFW_NATIVE_CONTEXT_API);
        GLFW.glfwWindowHint(GLFW.GLFW_VISIBLE, GLFW.GLFW_FALSE);
        GLFW.glfwWindowHint(GLFW.GLFW_RESIZABLE, GLFW.GLFW_TRUE);
        if (mcVersion != null) {
            String wmClass = "Minecraft* " + mcVersion;
            GLFW.glfwWindowHintString(GLFW.GLFW_X11_CLASS_NAME, wmClass);
            GLFW.glfwWindowHintString(GLFW.GLFW_X11_INSTANCE_NAME, wmClass);
        }

        long primaryMonitor = GLFW.glfwGetPrimaryMonitor();
        if (primaryMonitor == 0L) {
            crash("Failed to locate a primary monitor (glfwGetPrimaryMonitor returned 0).");
            throw new IllegalStateException("Cannot find a primary monitor");
        }
        GLFWVidMode vidMode = GLFW.glfwGetVideoMode(primaryMonitor);
        if (vidMode == null) {
            crash("Failed to query the current display video mode.");
            throw new IllegalStateException("Cannot query display video mode");
        }

        AtomicBoolean windowCreated = new AtomicBoolean(false);
        ScheduledFuture<?> watchdog = renderScheduler.schedule(() -> {
            if (!windowCreated.get()) {
                crash("Timed out trying to set up the game window.");
            }
        }, 30L, TimeUnit.SECONDS);

        List<String> skipVersions = FMLConfig.getListConfigValue(FMLConfig.ConfigValue.EARLY_WINDOW_SKIP_GL_VERSIONS);
        String[] attemptErrors = new String[GL_VERSIONS.length];
        long createdHandle = 0L;
        int attemptedIndex = 0;

        while (createdHandle == 0L && attemptedIndex < GL_VERSIONS.length) {
            int major = GL_VERSIONS[attemptedIndex][0];
            int minor = GL_VERSIONS[attemptedIndex][1];
            String versionTag = major + "." + minor;
            if (skipVersions.contains(versionTag)) {
                LOGGER.info("Skipping GL version {}", versionTag);
                attemptedIndex++;
                continue;
            }
            LOGGER.info("Trying GL version {}", versionTag);
            GLFW.glfwWindowHint(GLFW.GLFW_CONTEXT_VERSION_MAJOR, major);
            GLFW.glfwWindowHint(GLFW.GLFW_CONTEXT_VERSION_MINOR, minor);
            GLFW.glfwWindowHint(GLFW.GLFW_OPENGL_PROFILE, GLFW.GLFW_OPENGL_CORE_PROFILE);
            GLFW.glfwWindowHint(GLFW.GLFW_OPENGL_FORWARD_COMPAT, GLFW.GLFW_TRUE);

            createdHandle = GLFW.glfwCreateWindow(winWidth, winHeight, "AppleTrain", 0L, 0L);
            int idx = attemptedIndex;
            handleLastGLFWError((code, desc) ->
                    attemptErrors[idx] = String.format("Trying %d.%d: GLFW error: [0x%X]%s", major, minor, code, desc));
            attemptedIndex++;
        }

        windowCreated.set(true);
        watchdog.cancel(true);

        if (createdHandle == 0L) {
            StringJoiner details = new StringJoiner("\n");
            for (String err : attemptErrors) {
                if (err != null) details.add(err);
            }
            crash("Failed to create a GLFW OpenGL window.\n" + details);
            throw new IllegalStateException("Failed to create a GLFW window with any profile");
        }

        int actualMajor = GLFW.glfwGetWindowAttrib(createdHandle, GLFW.GLFW_CONTEXT_VERSION_MAJOR);
        int actualMinor = GLFW.glfwGetWindowAttrib(createdHandle, GLFW.GLFW_CONTEXT_VERSION_MINOR);
        this.glVersion = actualMajor + "." + actualMinor;
        this.window = createdHandle;
        LOGGER.info("Created AppleTrain early window with GL version {}", this.glVersion);

        int[] xBuf = new int[1];
        int[] yBuf = new int[1];
        GLFW.glfwGetMonitorPos(primaryMonitor, xBuf, yBuf);
        int monX = xBuf[0];
        int monY = yBuf[0];

        if (this.maximized) {
            GLFW.glfwMaximizeWindow(createdHandle);
        }
        GLFW.glfwGetWindowSize(createdHandle, xBuf, yBuf);
        this.winWidth = xBuf[0];
        this.winHeight = yBuf[0];

        GLFW.glfwSetWindowPos(
                createdHandle,
                (vidMode.width() - this.winWidth) / 2 + monX,
                (vidMode.height() - this.winHeight) / 2 + monY
        );
        handleLastGLFWError((code, desc) ->
                LOGGER.debug("Suppressing GLFW window position error: [0x{}]{}", Integer.toHexString(code), desc));

        applyWindowIcon(createdHandle);

        GLFW.glfwSetFramebufferSizeCallback(createdHandle, this::onFramebufferResize);
        GLFW.glfwSetWindowPosCallback(createdHandle, this::onWindowMove);
        GLFW.glfwSetWindowSizeCallback(createdHandle, this::onWindowResize);

        // Clear the initial backbuffer to solid black on the main thread before showing the window
        // so the compositor never flashes an uninitialized white or red frame.
        GLFW.glfwMakeContextCurrent(createdHandle);
        GL.createCapabilities();
        GL32C.glClearColor(0f, 0f, 0f, 1f);
        GL32C.glClear(GL32C.GL_COLOR_BUFFER_BIT);
        GLFW.glfwSwapBuffers(createdHandle);
        GLFW.glfwMakeContextCurrent(0L);
        GL.setCapabilities(null);

        GLFW.glfwShowWindow(createdHandle);

        GLFW.glfwGetWindowPos(createdHandle, xBuf, yBuf);
        handleLastGLFWError((code, desc) ->
                LOGGER.debug("Suppressing GLFW get window position error: [0x{}]{}", Integer.toHexString(code), desc));
        this.winX = xBuf[0];
        this.winY = yBuf[0];

        GLFW.glfwGetFramebufferSize(createdHandle, xBuf, yBuf);
        this.fbWidth = Math.max(1, xBuf[0]);
        this.fbHeight = Math.max(1, yBuf[0]);
        GLFW.glfwPollEvents();
    }

    private void applyWindowIcon(long handle) {
        try {
            ByteBuffer encoded = readResourceBytes("icon.png");
            if (encoded == null) return;
            try (MemoryStack stack = MemoryStack.stackPush()) {
                IntBuffer w = stack.mallocInt(1);
                IntBuffer h = stack.mallocInt(1);
                IntBuffer comp = stack.mallocInt(1);
                STBImage.stbi_set_flip_vertically_on_load(false);
                ByteBuffer pixels = STBImage.stbi_load_from_memory(encoded, w, h, comp, 4);
                if (pixels != null) {
                    try {
                        GLFWImage.Buffer icons = GLFWImage.malloc(1, stack);
                        icons.position(0).width(w.get(0)).height(h.get(0)).pixels(pixels);
                        GLFW.glfwSetWindowIcon(handle, icons);
                        handleLastGLFWError((code, desc) ->
                                LOGGER.debug("Suppressing GLFW icon error: [0x{}]{}", Integer.toHexString(code), desc));
                    } finally {
                        STBImage.stbi_image_free(pixels);
                    }
                }
            } finally {
                MemoryUtil.memFree(encoded);
            }
        } catch (Throwable t) {
            LOGGER.debug("Unable to set early window icon", t);
        }
    }

    private void initRender() {
        try {
            GLFW.glfwMakeContextCurrent(window);
            GLFW.glfwSwapInterval(1);
            this.renderThreadCaps = GL.createCapabilities();
            LOGGER.info("AppleTrain early GL info: {} GL version {}, {}",
                    GL32C.glGetString(GL32C.GL_RENDERER),
                    GL32C.glGetString(GL32C.GL_VERSION),
                    GL32C.glGetString(GL32C.GL_VENDOR));

            initShader();
            initBuffers();
            this.atlasTexture = loadAtlasTexture();
            this.scene.startIfNeeded();

            // Render frame 0 immediately so the animation starts on the very first swap.
            drawScene(this.fbWidth, this.fbHeight, computeEarlyProgress());
            GLFW.glfwSwapBuffers(window);
        } catch (Throwable t) {
            LOGGER.error("Failed to initialize AppleTrain early renderer", t);
        } finally {
            GLFW.glfwMakeContextCurrent(0L);
            GL.setCapabilities(null);
        }

        if (!closed.get() && !handedOff) {
            this.windowTick = this.renderScheduler.scheduleAtFixedRate(
                    this::renderThreadTick, 16L, 16L, TimeUnit.MILLISECONDS);
        }
    }

    private void initShader() {
        int vs = compileShader(GL32C.GL_VERTEX_SHADER, VERTEX_SHADER);
        int fs = compileShader(GL32C.GL_FRAGMENT_SHADER, FRAGMENT_SHADER);
        int program = GL32C.glCreateProgram();
        GL32C.glBindAttribLocation(program, 0, "aPos");
        GL32C.glBindAttribLocation(program, 1, "aUv");
        GL32C.glBindAttribLocation(program, 2, "aColor");
        GL32C.glAttachShader(program, vs);
        GL32C.glAttachShader(program, fs);
        GL32C.glLinkProgram(program);
        if (GL32C.glGetProgrami(program, GL32C.GL_LINK_STATUS) == GL32C.GL_FALSE) {
            String log = GL32C.glGetProgramInfoLog(program);
            GL32C.glDeleteShader(vs);
            GL32C.glDeleteShader(fs);
            GL32C.glDeleteProgram(program);
            throw new IllegalStateException("Failed to link early splash shader: " + log);
        }
        GL32C.glDetachShader(program, vs);
        GL32C.glDetachShader(program, fs);
        GL32C.glDeleteShader(vs);
        GL32C.glDeleteShader(fs);

        this.shaderProgram = program;
        this.screenSizeUniform = GL32C.glGetUniformLocation(program, "uScreenSize");
        int texUniform = GL32C.glGetUniformLocation(program, "uTex");
        GL32C.glUseProgram(program);
        GL32C.glUniform1i(texUniform, 0);
        GL32C.glUseProgram(0);
    }

    private static int compileShader(int type, String source) {
        int shader = GL32C.glCreateShader(type);
        GL32C.glShaderSource(shader, source);
        GL32C.glCompileShader(shader);
        if (GL32C.glGetShaderi(shader, GL32C.GL_COMPILE_STATUS) == GL32C.GL_FALSE) {
            String log = GL32C.glGetShaderInfoLog(shader);
            GL32C.glDeleteShader(shader);
            throw new IllegalStateException("Failed to compile early splash shader: " + log);
        }
        return shader;
    }

    private void initBuffers() {
        this.vertexBuffer = MemoryUtil.memAllocFloat(INITIAL_QUAD_CAPACITY * 6 * FLOATS_PER_VERTEX);
        this.vao = GL32C.glGenVertexArrays();
        this.vbo = GL32C.glGenBuffers();
        GL32C.glBindVertexArray(this.vao);
        GL32C.glBindBuffer(GL32C.GL_ARRAY_BUFFER, this.vbo);
        this.vboByteCapacity = this.vertexBuffer.capacity() * Float.BYTES;
        GL32C.glBufferData(GL32C.GL_ARRAY_BUFFER, this.vboByteCapacity, GL32C.GL_STREAM_DRAW);

        int stride = FLOATS_PER_VERTEX * Float.BYTES;
        GL32C.glEnableVertexAttribArray(0);
        GL32C.glVertexAttribPointer(0, 2, GL32C.GL_FLOAT, false, stride, 0L);
        GL32C.glEnableVertexAttribArray(1);
        GL32C.glVertexAttribPointer(1, 2, GL32C.GL_FLOAT, false, stride, 2L * Float.BYTES);
        GL32C.glEnableVertexAttribArray(2);
        GL32C.glVertexAttribPointer(2, 4, GL32C.GL_FLOAT, false, stride, 4L * Float.BYTES);

        GL32C.glBindBuffer(GL32C.GL_ARRAY_BUFFER, 0);
        GL32C.glBindVertexArray(0);
    }

    private int loadAtlasTexture() throws IOException {
        ByteBuffer encoded = readResourceBytes("atlas.png");
        if (encoded == null) {
            throw new IOException("Missing startup asset atlas.png");
        }
        try (MemoryStack stack = MemoryStack.stackPush()) {
            IntBuffer w = stack.mallocInt(1);
            IntBuffer h = stack.mallocInt(1);
            IntBuffer comp = stack.mallocInt(1);
            STBImage.stbi_set_flip_vertically_on_load(false);
            ByteBuffer pixels = STBImage.stbi_load_from_memory(encoded, w, h, comp, 4);
            if (pixels == null) {
                throw new IOException("Failed to decode atlas.png: " + STBImage.stbi_failure_reason());
            }
            try {
                int texId = GL32C.glGenTextures();
                GL32C.glActiveTexture(GL32C.GL_TEXTURE0);
                GL32C.glBindTexture(GL32C.GL_TEXTURE_2D, texId);
                GL32C.glPixelStorei(GL32C.GL_UNPACK_ALIGNMENT, 1);
                GL32C.glPixelStorei(GL32C.GL_UNPACK_ROW_LENGTH, 0);
                GL32C.glPixelStorei(GL32C.GL_UNPACK_SKIP_ROWS, 0);
                GL32C.glPixelStorei(GL32C.GL_UNPACK_SKIP_PIXELS, 0);
                GL32C.glTexImage2D(GL32C.GL_TEXTURE_2D, 0, GL32C.GL_RGBA8, w.get(0), h.get(0), 0,
                        GL32C.GL_RGBA, GL32C.GL_UNSIGNED_BYTE, pixels);
                GL32C.glTexParameteri(GL32C.GL_TEXTURE_2D, GL32C.GL_TEXTURE_WRAP_S, GL32C.GL_CLAMP_TO_EDGE);
                GL32C.glTexParameteri(GL32C.GL_TEXTURE_2D, GL32C.GL_TEXTURE_WRAP_T, GL32C.GL_CLAMP_TO_EDGE);
                GL32C.glTexParameteri(GL32C.GL_TEXTURE_2D, GL32C.GL_TEXTURE_MIN_FILTER, GL32C.GL_LINEAR_MIPMAP_LINEAR);
                GL32C.glTexParameteri(GL32C.GL_TEXTURE_2D, GL32C.GL_TEXTURE_MAG_FILTER, GL32C.GL_LINEAR);
                GL32C.glTexParameteri(GL32C.GL_TEXTURE_2D, GL32C.GL_TEXTURE_MAX_LEVEL, 3);
                GL32C.glTexParameteri(GL32C.GL_TEXTURE_2D, GL32C.GL_TEXTURE_MAX_LOD, 3);
                GL32C.glGenerateMipmap(GL32C.GL_TEXTURE_2D);
                GL32C.glBindTexture(GL32C.GL_TEXTURE_2D, 0);
                return texId;
            } finally {
                STBImage.stbi_image_free(pixels);
            }
        } finally {
            MemoryUtil.memFree(encoded);
        }
    }

    private static ByteBuffer readResourceBytes(String name) throws IOException {
        try (InputStream input = StartupScene.resource(name)) {
            byte[] bytes = input.readAllBytes();
            ByteBuffer buffer = MemoryUtil.memAlloc(bytes.length);
            buffer.put(bytes).flip();
            return buffer;
        } catch (IOException e) {
            if ("icon.png".equals(name)) {
                return null;
            }
            throw e;
        }
    }

    private void renderThreadTick() {
        if (closed.get() || handedOff || !renderLock.tryAcquire()) {
            return;
        }
        boolean contextAcquired = false;
        try {
            if (closed.get() || handedOff) {
                return;
            }
            long now = System.nanoTime();
            if (now < nextFrameTime) {
                return;
            }
            nextFrameTime = now + MIN_FRAME_TIME_NS;

            GLFW.glfwMakeContextCurrent(window);
            contextAcquired = true;
            if (this.renderThreadCaps != null) {
                GL.setCapabilities(this.renderThreadCaps);
            } else {
                this.renderThreadCaps = GL.createCapabilities();
            }
            drawScene(this.fbWidth, this.fbHeight, computeEarlyProgress());
            GLFW.glfwSwapBuffers(window);
        } catch (Throwable t) {
            LOGGER.error("Error rendering AppleTrain early frame", t);
        } finally {
            if (contextAcquired) {
                GLFW.glfwMakeContextCurrent(0L);
                GL.setCapabilities(null);
            }
            renderLock.release();
        }
    }

    private void renderOnMainThread() {
        if (closed.get() || shaderProgram == 0 || atlasTexture == 0) {
            return;
        }
        long now = System.nanoTime();
        if (now < nextFrameTime) {
            return;
        }
        nextFrameTime = now + MIN_FRAME_TIME_NS;

        int width;
        int height;
        int prevDrawFbo;
        int prevReadFbo;
        int prevProgram;
        int prevVao;
        int prevVbo;
        int prevActiveTex;
        int prevTex0;
        boolean prevBlend;
        int prevBlendSrcRgb;
        int prevBlendDstRgb;
        int prevBlendSrcAlpha;
        int prevBlendDstAlpha;
        boolean prevCull;
        boolean prevDepth;
        boolean prevScissor;
        int vpX, vpY, vpW, vpH;
        float clearR, clearG, clearB, clearA;

        try (MemoryStack stack = MemoryStack.stackPush()) {
            IntBuffer wBuf = stack.mallocInt(1);
            IntBuffer hBuf = stack.mallocInt(1);
            GLFW.glfwGetFramebufferSize(window, wBuf, hBuf);
            width = wBuf.get(0);
            height = hBuf.get(0);
            if (width <= 0 || height <= 0) {
                return;
            }
            IntBuffer vp = stack.mallocInt(4);
            GL32C.glGetIntegerv(GL32C.GL_VIEWPORT, vp);
            vpX = vp.get(0);
            vpY = vp.get(1);
            vpW = vp.get(2);
            vpH = vp.get(3);
            FloatBuffer cc = stack.mallocFloat(4);
            GL32C.glGetFloatv(GL32C.GL_COLOR_CLEAR_VALUE, cc);
            clearR = cc.get(0);
            clearG = cc.get(1);
            clearB = cc.get(2);
            clearA = cc.get(3);
        }

        prevDrawFbo = GL32C.glGetInteger(GL32C.GL_DRAW_FRAMEBUFFER_BINDING);
        prevReadFbo = GL32C.glGetInteger(GL32C.GL_READ_FRAMEBUFFER_BINDING);
        prevProgram = GL32C.glGetInteger(GL32C.GL_CURRENT_PROGRAM);
        prevVao = GL32C.glGetInteger(GL32C.GL_VERTEX_ARRAY_BINDING);
        prevVbo = GL32C.glGetInteger(GL32C.GL_ARRAY_BUFFER_BINDING);
        prevActiveTex = GL32C.glGetInteger(GL32C.GL_ACTIVE_TEXTURE);
        GL32C.glActiveTexture(GL32C.GL_TEXTURE0);
        prevTex0 = GL32C.glGetInteger(GL32C.GL_TEXTURE_BINDING_2D);
        prevBlend = GL32C.glIsEnabled(GL32C.GL_BLEND);
        prevBlendSrcRgb = GL32C.glGetInteger(GL32C.GL_BLEND_SRC_RGB);
        prevBlendDstRgb = GL32C.glGetInteger(GL32C.GL_BLEND_DST_RGB);
        prevBlendSrcAlpha = GL32C.glGetInteger(GL32C.GL_BLEND_SRC_ALPHA);
        prevBlendDstAlpha = GL32C.glGetInteger(GL32C.GL_BLEND_DST_ALPHA);
        prevCull = GL32C.glIsEnabled(GL32C.GL_CULL_FACE);
        prevDepth = GL32C.glIsEnabled(GL32C.GL_DEPTH_TEST);
        prevScissor = GL32C.glIsEnabled(GL32C.GL_SCISSOR_TEST);

        try {
            GL32C.glBindFramebuffer(GL32C.GL_FRAMEBUFFER, 0);
            drawScene(width, height, computeEarlyProgress());
            GLFW.glfwSwapBuffers(window);
        } finally {
            GL32C.glBindFramebuffer(GL32C.GL_DRAW_FRAMEBUFFER, prevDrawFbo);
            GL32C.glBindFramebuffer(GL32C.GL_READ_FRAMEBUFFER, prevReadFbo);
            GL32C.glViewport(vpX, vpY, vpW, vpH);
            GL32C.glClearColor(clearR, clearG, clearB, clearA);
            GL32C.glUseProgram(prevProgram);
            GL32C.glBindVertexArray(prevVao);
            GL32C.glBindBuffer(GL32C.GL_ARRAY_BUFFER, prevVbo);
            GL32C.glActiveTexture(GL32C.GL_TEXTURE0);
            GL32C.glBindTexture(GL32C.GL_TEXTURE_2D, prevTex0);
            GL32C.glActiveTexture(prevActiveTex);
            if (prevBlend) GL32C.glEnable(GL32C.GL_BLEND); else GL32C.glDisable(GL32C.GL_BLEND);
            GL32C.glBlendFuncSeparate(prevBlendSrcRgb, prevBlendDstRgb, prevBlendSrcAlpha, prevBlendDstAlpha);
            if (prevCull) GL32C.glEnable(GL32C.GL_CULL_FACE); else GL32C.glDisable(GL32C.GL_CULL_FACE);
            if (prevDepth) GL32C.glEnable(GL32C.GL_DEPTH_TEST); else GL32C.glDisable(GL32C.GL_DEPTH_TEST);
            if (prevScissor) GL32C.glEnable(GL32C.GL_SCISSOR_TEST); else GL32C.glDisable(GL32C.GL_SCISSOR_TEST);
        }
    }

    private void drawScene(int width, int height, float targetProgress) {
        if (width <= 0 || height <= 0) return;

        GL32C.glViewport(0, 0, width, height);
        GL32C.glDisable(GL32C.GL_SCISSOR_TEST);
        GL32C.glDisable(GL32C.GL_DEPTH_TEST);
        GL32C.glDisable(GL32C.GL_CULL_FACE);
        GL32C.glEnable(GL32C.GL_BLEND);
        GL32C.glBlendFunc(GL32C.GL_SRC_ALPHA, GL32C.GL_ONE_MINUS_SRC_ALPHA);
        GL32C.glClearColor(0f, 0f, 0f, 1f);
        GL32C.glClear(GL32C.GL_COLOR_BUFFER_BIT);

        if (shaderProgram == 0 || atlasTexture == 0 || vertexBuffer == null) {
            return;
        }

        vertexFloatsWritten = 0;
        vertexBuffer.clear();
        scene.emitQuads(width, height, targetProgress, this::appendQuad);
        if (vertexFloatsWritten == 0) {
            return;
        }

        vertexBuffer.position(0);
        vertexBuffer.limit(vertexFloatsWritten);

        GL32C.glUseProgram(shaderProgram);
        GL32C.glUniform2f(screenSizeUniform, (float) width, (float) height);
        GL32C.glActiveTexture(GL32C.GL_TEXTURE0);
        GL32C.glBindTexture(GL32C.GL_TEXTURE_2D, atlasTexture);
        GL32C.glBindVertexArray(vao);
        GL32C.glBindBuffer(GL32C.GL_ARRAY_BUFFER, vbo);

        int byteCount = vertexFloatsWritten * Float.BYTES;
        if (byteCount > vboByteCapacity) {
            vboByteCapacity = byteCount;
            GL32C.glBufferData(GL32C.GL_ARRAY_BUFFER, vertexBuffer, GL32C.GL_STREAM_DRAW);
        } else {
            GL32C.glBufferSubData(GL32C.GL_ARRAY_BUFFER, 0L, vertexBuffer);
        }

        GL32C.glDrawArrays(GL32C.GL_TRIANGLES, 0, vertexFloatsWritten / FLOATS_PER_VERTEX);

        GL32C.glBindBuffer(GL32C.GL_ARRAY_BUFFER, 0);
        GL32C.glBindVertexArray(0);
        GL32C.glBindTexture(GL32C.GL_TEXTURE_2D, 0);
        GL32C.glUseProgram(0);
    }

    private void appendQuad(float x0, float y0, float u0, float v0,
                            float x1, float y1, float u1, float v1,
                            float x2, float y2, float u2, float v2,
                            float x3, float y3, float u3, float v3,
                            int argb) {
        int needed = vertexFloatsWritten + 6 * FLOATS_PER_VERTEX;
        if (needed > vertexBuffer.capacity()) {
            int newCapacity = Math.max(needed, vertexBuffer.capacity() * 2);
            vertexBuffer = MemoryUtil.memRealloc(vertexBuffer, newCapacity);
            vertexBuffer.clear();
        }

        float a = ((argb >>> 24) & 0xff) / 255f;
        float r = ((argb >>> 16) & 0xff) / 255f;
        float g = ((argb >>> 8) & 0xff) / 255f;
        float b = (argb & 0xff) / 255f;

        putVertex(x0, y0, u0, v0, r, g, b, a);
        putVertex(x1, y1, u1, v1, r, g, b, a);
        putVertex(x2, y2, u2, v2, r, g, b, a);

        putVertex(x0, y0, u0, v0, r, g, b, a);
        putVertex(x2, y2, u2, v2, r, g, b, a);
        putVertex(x3, y3, u3, v3, r, g, b, a);
    }

    private void putVertex(float x, float y, float u, float v, float r, float g, float b, float a) {
        int i = vertexFloatsWritten;
        vertexBuffer.put(i, x);
        vertexBuffer.put(i + 1, y);
        vertexBuffer.put(i + 2, u);
        vertexBuffer.put(i + 3, v);
        vertexBuffer.put(i + 4, r);
        vertexBuffer.put(i + 5, g);
        vertexBuffer.put(i + 6, b);
        vertexBuffer.put(i + 7, a);
        vertexFloatsWritten = i + FLOATS_PER_VERTEX;
    }

    private float computeEarlyProgress() {
        float target = earlyStageFloor;
        List<ProgressMeter> meters = StartupNotificationManager.getCurrentProgress();
        if (!meters.isEmpty()) {
            float meterSum = 0f;
            int counted = 0;
            for (ProgressMeter meter : meters) {
                if (meter.steps() > 0) {
                    meterSum += Math.clamp(meter.progress(), 0f, 1f);
                    counted++;
                }
            }
            if (counted > 0) {
                float avg = meterSum / counted;
                if (handedOff) {
                    target = Math.max(target, 0.28f + 0.07f * avg);
                } else {
                    target = Math.max(target, earlyStageFloor + 0.14f * avg);
                }
            }
        }
        earlyProgress = Math.max(earlyProgress, Math.min(EARLY_PROGRESS_CAP, target));
        return earlyProgress;
    }

    @Override
    public long setupMinecraftWindow(IntSupplier width, IntSupplier height,
                                     Supplier<String> title, LongSupplier monitor) {
        try {
            if (initializationFuture != null) {
                initializationFuture.get(30L, TimeUnit.SECONDS);
            }
        } catch (InterruptedException | ExecutionException e) {
            throw new RuntimeException(e);
        } catch (TimeoutException e) {
            Thread.dumpStack();
            crash("Timed out waiting 30 seconds for the early display to initialize.");
        }

        ImmediateWindowHandler.updateProgress("Initializing Game Graphics");
        this.earlyStageFloor = Math.max(this.earlyStageFloor, 0.28f);
        this.handedOff = true;

        ScheduledFuture<?> tick = this.windowTick;
        if (tick != null) {
            while (!tick.isDone()) {
                tick.cancel(false);
            }
            this.windowTick = null;
        }

        boolean acquired = false;
        for (int tries = 0; !acquired; tries++) {
            try {
                acquired = renderLock.tryAcquire(100L, TimeUnit.MILLISECONDS);
            } catch (InterruptedException e) {
                Thread.interrupted();
            }
            if (!acquired && tries >= 9) {
                Thread.dumpStack();
                crash("Failed to acquire early display handoff lock within 1 second.");
            }
        }
        renderLock.release();

        GLFW.glfwMakeContextCurrent(window);
        GL.createCapabilities();
        GLFW.glfwSetWindowTitle(window, title.get());
        GLFW.glfwSwapInterval(0);

        GLFWFramebufferSizeCallback fbCb = GLFW.glfwSetFramebufferSizeCallback(window, null);
        if (fbCb != null) fbCb.free();
        GLFWWindowPosCallback posCb = GLFW.glfwSetWindowPosCallback(window, null);
        if (posCb != null) posCb.free();
        GLFWWindowSizeCallback sizeCb = GLFW.glfwSetWindowSizeCallback(window, null);
        if (sizeCb != null) sizeCb.free();

        this.repaintTick = this::renderOnMainThread;
        return window;
    }

    @Override
    public boolean positionWindow(Optional<Object> monitor, IntConsumer widthSetter, IntConsumer heightSetter,
                                  IntConsumer xSetter, IntConsumer ySetter) {
        widthSetter.accept(this.winWidth);
        heightSetter.accept(this.winHeight);
        xSetter.accept(this.winX);
        ySetter.accept(this.winY);
        return true;
    }

    @Override
    public void updateFramebufferSize(IntConsumer width, IntConsumer height) {
        width.accept(this.fbWidth);
        height.accept(this.fbHeight);
    }

    @Override
    public void updateModuleReads(ModuleLayer layer) {
        this.earlyStageFloor = Math.max(this.earlyStageFloor, 0.20f);
        Optional<Module> appletrainMod = layer.findModule("appletrain");
        if (appletrainMod.isPresent()) {
            try {
                Module mod = appletrainMod.get();
                getClass().getModule().addReads(mod);
                Class<?> overlayClass = Class.forName(mod, "com.mike5321.appletrain.client.startup.AppleTrainLoadingOverlay");
                for (Method method : overlayClass.getMethods()) {
                    if (Modifier.isStatic(method.getModifiers()) && "newInstance".equals(method.getName())) {
                        this.overlayFactory = method;
                        this.overlayFallbackNoViz = false;
                        return;
                    }
                }
            } catch (Throwable t) {
                LOGGER.warn("Failed to bind AppleTrainLoadingOverlay; falling back to default overlay", t);
            }
        }

        // Fallback if appletrain could not be loaded (for instance, on a fatal dependency error screen).
        Optional<Module> neoForgeMod = layer.findModule("neoforge");
        if (neoForgeMod.isPresent()) {
            try {
                Module mod = neoForgeMod.get();
                getClass().getModule().addReads(mod);
                Class<?> fallbackClass = Class.forName(mod, "net.neoforged.neoforge.client.loading.NoVizFallback");
                for (Method method : fallbackClass.getMethods()) {
                    if (Modifier.isStatic(method.getModifiers()) && "loadingOverlay".equals(method.getName())) {
                        this.overlayFactory = method;
                        this.overlayFallbackNoViz = true;
                        return;
                    }
                }
            } catch (Throwable t) {
                LOGGER.error("Failed to bind NoVizFallback loading overlay", t);
            }
        }
    }

    @Override
    @SuppressWarnings("unchecked")
    public <T> Supplier<T> loadingOverlay(Supplier<?> mc, Supplier<?> ri,
                                          Consumer<Optional<Throwable>> ex, boolean fade) {
        this.repaintTick = () -> {};
        if (this.overlayFactory == null) {
            throw new IllegalStateException("Loading overlay factory was never initialized");
        }
        try {
            if (this.overlayFallbackNoViz) {
                close();
                return (Supplier<T>) this.overlayFactory.invoke(null, mc, ri, ex, fade);
            }
            return (Supplier<T>) this.overlayFactory.invoke(null, mc, ri, ex, this);
        } catch (Throwable t) {
            throw new IllegalStateException("Failed to create loading overlay", t);
        }
    }

    @Override
    public void periodicTick() {
        GLFW.glfwPollEvents();
        this.repaintTick.run();
    }

    @Override
    public String getGLVersion() {
        return this.glVersion;
    }

    @Override
    public void crash(String message) {
        String full = "Failed to initialize the mod loading system and display.\n\nFailure details:\n" + message;
        LOGGER.error("EARLY DISPLAY ERROR\n{}", full);
        try {
            TinyFileDialogs.tinyfd_messageBox("AppleTrain", full, "ok", "error", false);
        } catch (Throwable ignored) {
        }
    }

    public StartupScene getScene() {
        return this.scene;
    }

    public int getAtlasTextureId() {
        return this.atlasTexture;
    }

    public void close() {
        if (!closed.compareAndSet(false, true)) {
            return;
        }
        this.repaintTick = () -> {};
        ScheduledFuture<?> tick = this.windowTick;
        if (tick != null) {
            tick.cancel(false);
            this.windowTick = null;
        }
        if (this.renderScheduler != null) {
            this.renderScheduler.shutdownNow();
        }
        boolean hasGl = false;
        try {
            hasGl = GL.getCapabilities() != null;
        } catch (IllegalStateException ignored) {
        }
        if (hasGl) {
            if (this.shaderProgram != 0) {
                GL32C.glDeleteProgram(this.shaderProgram);
                this.shaderProgram = 0;
            }
            if (this.vao != 0) {
                GL32C.glDeleteVertexArrays(this.vao);
                this.vao = 0;
            }
            if (this.vbo != 0) {
                GL32C.glDeleteBuffers(this.vbo);
                this.vbo = 0;
            }
            if (this.atlasTexture != 0) {
                GL32C.glDeleteTextures(this.atlasTexture);
                this.atlasTexture = 0;
            }
        }
        if (this.vertexBuffer != null) {
            MemoryUtil.memFree(this.vertexBuffer);
            this.vertexBuffer = null;
        }
    }

    private void onWindowResize(long handle, int width, int height) {
        if (handle == this.window && width != 0 && height != 0) {
            this.winWidth = width;
            this.winHeight = height;
        }
    }

    private void onFramebufferResize(long handle, int width, int height) {
        if (handle == this.window && width != 0 && height != 0) {
            this.fbWidth = width;
            this.fbHeight = height;
        }
    }

    private void onWindowMove(long handle, int x, int y) {
        if (handle == this.window) {
            this.winX = x;
            this.winY = y;
        }
    }

    private static void handleLastGLFWError(BiConsumer<Integer, String> consumer) {
        try (MemoryStack stack = MemoryStack.stackPush()) {
            PointerBuffer descBuf = stack.mallocPointer(1);
            int code = GLFW.glfwGetError(descBuf);
            if (code != GLFW.GLFW_NO_ERROR) {
                long ptr = descBuf.get(0);
                String desc = ptr == 0L ? "" : MemoryUtil.memUTF8(ptr);
                consumer.accept(code, desc);
            }
        }
    }
}
