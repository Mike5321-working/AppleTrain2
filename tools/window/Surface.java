import org.lwjgl.egl.EGL;
import org.lwjgl.opengl.GL;
import org.lwjgl.PointerBuffer;
import org.lwjgl.system.MemoryStack;
import static org.lwjgl.egl.EGL14.*;
import static org.lwjgl.opengl.GL32.*;

/** Headless OpenGL test context. No game window or save is needed. */
final class Surface implements AutoCloseable {
    private final long display, surface, context;

    Surface(int w, int h) {
        try (var mem = MemoryStack.stackPush()) {
            display = eglGetDisplay(EGL_DEFAULT_DISPLAY);
            if (!eglInitialize(display, mem.mallocInt(1), mem.mallocInt(1))) throw new IllegalStateException("EGL initialization");
            EGL.createDisplayCapabilities(display);
            PointerBuffer config = mem.mallocPointer(1);
            if (!eglBindAPI(EGL_OPENGL_API) || !eglChooseConfig(display, mem.ints(
                EGL_SURFACE_TYPE,EGL_PBUFFER_BIT,EGL_RENDERABLE_TYPE,EGL_OPENGL_BIT,
                EGL_DEPTH_SIZE,24,EGL_RED_SIZE,8,EGL_GREEN_SIZE,8,EGL_BLUE_SIZE,8,EGL_NONE),
                config,mem.mallocInt(1))) throw new IllegalStateException("EGL config");
            surface = eglCreatePbufferSurface(display,config.get(0),mem.ints(EGL_WIDTH,w,EGL_HEIGHT,h,EGL_NONE));
            context = eglCreateContext(display,config.get(0),EGL_NO_CONTEXT,mem.ints(EGL_NONE));
            if (!eglMakeCurrent(display,surface,surface,context)) throw new IllegalStateException("EGL context");
            GL.createCapabilities();
            System.err.println(glGetString(GL_RENDERER));
        }
    }
    public void close() {
        GL.setCapabilities(null);
        eglMakeCurrent(display,0,0,0);
        eglDestroySurface(display,surface);
        eglDestroyContext(display,context);
        eglTerminate(display);
    }
}
