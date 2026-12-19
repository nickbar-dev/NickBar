package com.example.nickbar.desktop;

import java.awt.Frame;
import java.awt.Rectangle;
import java.awt.GraphicsConfiguration;
import java.awt.Insets;
import java.awt.Toolkit;
import java.awt.event.*;
import javax.swing.Timer;

/**
 * Non-exclusive fullscreen. The player route is independent of the native
 * window placement. No graphics-device lease or always-on-top flag is used.
 */
public final class BorderlessPresentation implements AutoCloseable {
    interface Port {
        int state();
        void state(int value);
        Rectangle bounds();
        void bounds(Rectangle value);
        Rectangle monitor();
        default Rectangle workArea() { return monitor(); }
    }

    // Pure geometry policy, also exercised by the headless regression test.
    static final class Geometry {
        static final long DURATION_NS = 290_000_000L;
        final Port port;
        Rectangle floatingBounds, screen;
        boolean immersive, restoreMaximized, restoring;
        Rectangle animationFrom, animationTo;
        long animationStarted;
        Boolean normalTarget;
        Geometry(Port port) { this.port = port; rememberFloating(); }

        boolean animating() { return animationTo != null; }

        void rememberFloating() {
            if (!immersive && !restoring && !animating() && port.state() == Frame.NORMAL) {
                Rectangle bounds = port.bounds();
                if (bounds.width > 0 && bounds.height > 0) floatingBounds = new Rectangle(bounds);
            }
        }

        boolean request(boolean requested) {
            return request(requested, false, System.nanoTime(), false);
        }

        boolean request(boolean requested, boolean motion, long now, boolean wasMaximized) {
            if (immersive == requested) {
                // Turning animations off while in flight immediately reaches the chosen target.
                if (!motion && animating()) completeAnimation();
                return false;
            }
            Rectangle before = new Rectangle(port.bounds());
            if (requested) {
                // A click during maximize/restore uses the intended native placement.
                if (normalTarget != null) {
                    restoreMaximized = normalTarget;
                    restoring = true;
                }
                if (!restoring) {
                    // Compose can already have changed the native resizable style when
                    // this runs. Use the explicit placement captured before entering too.
                    if (!wasMaximized) rememberFloating();
                    restoreMaximized = wasMaximized || (port.state() & Frame.MAXIMIZED_BOTH) != 0;
                }
                cancelAnimation();
                restoring = false;
                screen = new Rectangle(port.monitor());
                immersive = true;
                if (motion && !restoreMaximized && (port.state() & Frame.ICONIFIED) == 0
                        && port.state() == Frame.NORMAL && !before.equals(screen)) {
                    startAnimation(before, screen, now);
                } else fitScreen();
            } else {
                cancelAnimation();
                immersive = false;
                restoring = true;
                if (motion && !restoreMaximized && floatingBounds != null &&
                        (port.state() & Frame.ICONIFIED) == 0 && port.state() == Frame.NORMAL &&
                        !before.equals(floatingBounds)) {
                    startAnimation(before, floatingBounds, now);
                } else restoreGeometry();
            }
            return true;
        }

        boolean toggleMaximized(boolean motion, long now) {
            if (immersive || (port.state() & Frame.ICONIFIED) != 0) return false;
            boolean maximized = normalTarget != null ? normalTarget :
                    (restoring ? restoreMaximized : (port.state() & Frame.MAXIMIZED_BOTH) != 0);
            boolean target = !maximized;
            Rectangle before = new Rectangle(port.bounds());
            if (!maximized) rememberFloating();
            cancelAnimation();
            restoring = true;
            restoreMaximized = target;
            if (!motion || floatingBounds == null) {
                restoreGeometry();
                return true;
            }
            Rectangle end = target ? port.workArea() : floatingBounds;
            if (port.state() != Frame.NORMAL) {
                port.state(Frame.NORMAL);
                // Restore may have already changed the bounds. Keep the visible
                // starting rectangle until the animation's first tick.
                port.bounds(before);
            }
            if (before.equals(end)) restoreGeometry();
            else {
                startAnimation(before, end, now);
                normalTarget = target;
            }
            return true;
        }

        private void startAnimation(Rectangle start, Rectangle end, long now) {
            animationFrom = new Rectangle(start);
            animationTo = new Rectangle(end);
            animationStarted = now;
        }

        private void cancelAnimation() {
            animationFrom = null;
            animationTo = null;
            normalTarget = null;
        }

        private void completeAnimation() {
            if (!animating()) return;
            Rectangle target = new Rectangle(animationTo);
            Boolean finalMaximized = normalTarget;
            cancelAnimation();
            if ((port.state() & Frame.ICONIFIED) == 0) {
                if (!port.bounds().equals(target)) port.bounds(target);
                if (Boolean.TRUE.equals(finalMaximized)) port.state(Frame.MAXIMIZED_BOTH);
            }
        }

        // A single coalesced EDT timer calls this. No sleeps or background AWT writes.
        boolean advance(long now) {
            if (!animating()) return false;
            if ((port.state() & Frame.ICONIFIED) != 0) {
                cancelAnimation();
                return false;
            }
            double fraction = Math.min(1.0, Math.max(0.0, (now - animationStarted) / (double) DURATION_NS));
            // Fast start, gentle settle. Exact endpoint instead of accumulated deltas.
            double eased = 1.0 - Math.pow(1.0 - fraction, 3.0);
            Rectangle from = animationFrom, to = animationTo;
            Rectangle next = new Rectangle(
                    interpolate(from.x, to.x, eased), interpolate(from.y, to.y, eased),
                    interpolate(from.width, to.width, eased), interpolate(from.height, to.height, eased));
            if (fraction >= 1.0) {
                completeAnimation();
                return false;
            }
            if (!port.bounds().equals(next)) port.bounds(next);
            return true;
        }

        private static int interpolate(int a, int b, double t) {
            return (int) Math.round(a + (b - (double) a) * t);
        }

        void focusGained() {
            if (immersive && !animating()) fitScreen();
        }

        void settle(boolean focused) {
            if (animating()) return;
            if (immersive && focused) fitScreen();
            else if (restoring) {
                if ((port.state() & Frame.ICONIFIED) == 0) restoreGeometry();
                restoring = false;
            }
        }

        private void fitScreen() {
            if (screen == null || (port.state() & Frame.ICONIFIED) != 0) return;
            if (port.state() != Frame.NORMAL) port.state(Frame.NORMAL);
            if (!port.bounds().equals(screen)) port.bounds(screen);
        }

        private void restoreGeometry() {
            if ((port.state() & Frame.ICONIFIED) != 0) return;
            if (restoreMaximized) {
                if ((port.state() & Frame.MAXIMIZED_BOTH) == 0) {
                    if (floatingBounds != null) port.bounds(floatingBounds);
                    port.state(Frame.MAXIMIZED_BOTH);
                }
            } else {
                if (port.state() != Frame.NORMAL) port.state(Frame.NORMAL);
                if (floatingBounds != null && !port.bounds().equals(floatingBounds))
                    port.bounds(floatingBounds);
            }
        }
    }

    private final Frame frame;
    private final Geometry geometry;
    private final Timer settle;
    private final Timer animation;
    private final ComponentAdapter geometryListener = new ComponentAdapter() {
        private void changed() {
            geometry.rememberFloating();
            if (geometry.immersive && !geometry.animating() && frame.isFocused()
                    && !frame.getBounds().equals(geometry.screen)) settle.restart();
        }
        @Override public void componentMoved(ComponentEvent e) { changed(); }
        @Override public void componentResized(ComponentEvent e) { changed(); }
    };
    private final WindowAdapter focusListener = new WindowAdapter() {
        @Override public void windowGainedFocus(WindowEvent e) {
            if (geometry.immersive) { geometry.focusGained(); settle.restart(); }
        }
    };

    public BorderlessPresentation(Frame frame) {
        this.frame = frame;
        geometry = new Geometry(new Port() {
            public int state() { return frame.getExtendedState(); }
            public void state(int value) { frame.setExtendedState(value); }
            public Rectangle bounds() { return frame.getBounds(); }
            public void bounds(Rectangle value) { frame.setBounds(value); }
            public Rectangle monitor() { return frame.getGraphicsConfiguration().getBounds(); }
            public Rectangle workArea() {
                GraphicsConfiguration config = frame.getGraphicsConfiguration();
                Rectangle area = new Rectangle(config.getBounds());
                Insets insets = Toolkit.getDefaultToolkit().getScreenInsets(config);
                area.x += insets.left; area.y += insets.top;
                area.width = Math.max(1, area.width-insets.left-insets.right);
                area.height = Math.max(1, area.height-insets.top-insets.bottom);
                return area;
            }
        });
        settle = new Timer(100, e -> geometry.settle(frame.isFocused()));
        settle.setRepeats(false);
        animation = new Timer(16, e -> {
            if (!geometry.advance(System.nanoTime())) {
                ((Timer) e.getSource()).stop();
                settle.restart();
            }
        });
        animation.setCoalesce(true);
        frame.addComponentListener(geometryListener);
        frame.addWindowFocusListener(focusListener);
    }

    public void setImmersive(boolean requested) {
        setImmersive(requested, false, false);
    }

    public void setImmersive(boolean requested, boolean motion, boolean wasMaximized) {
        boolean changed = geometry.request(requested, motion, System.nanoTime(), wasMaximized);
        runTimers(changed);
    }

    public void toggleMaximized(boolean motion) {
        runTimers(geometry.toggleMaximized(motion, System.nanoTime()));
    }

    private void runTimers(boolean changed) {
        if (geometry.animating()) {
            settle.stop();
            if (!animation.isRunning()) animation.start();
        } else {
            boolean wasAnimating = animation.isRunning();
            animation.stop();
            if (changed || wasAnimating) settle.restart();
        }
    }

    @Override public void close() {
        animation.stop();
        settle.stop();
        frame.removeComponentListener(geometryListener);
        frame.removeWindowFocusListener(focusListener);
    }
}
