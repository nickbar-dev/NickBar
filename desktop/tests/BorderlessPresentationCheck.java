package com.example.nickbar.desktop;

import java.awt.Frame;
import java.awt.Rectangle;

public final class BorderlessPresentationCheck {
    static final Rectangle NORMAL = new Rectangle(80, 60, 1180, 740);
    static final Rectangle SCREEN = new Rectangle(-1920, 0, 1920, 1080);
    static class Fake implements BorderlessPresentation.Port {
        int state = Frame.NORMAL;
        Rectangle bounds = new Rectangle(NORMAL);
        int changes;
        public int state() { return state; }
        public void state(int value) { state=value; changes++; }
        public Rectangle bounds() { return new Rectangle(bounds); }
        public void bounds(Rectangle value) { bounds=new Rectangle(value); changes++; }
        public Rectangle monitor() { return SCREEN; }
        public Rectangle workArea() { return new Rectangle(SCREEN.x,SCREEN.y,SCREEN.width,SCREEN.height-48); }
    }
    static void check(boolean condition,String message) {
        if (!condition) throw new AssertionError(message);
    }
    public static void main(String[] args) {
        Fake window = new Fake();
        var policy = new BorderlessPresentation.Geometry(window);
        check(policy.request(true),"enter");
        check(window.bounds.equals(SCREEN),"fit secondary monitor");
        check(!policy.request(true),"changing panels is not a second fullscreen request");
        window.bounds = new Rectangle(NORMAL); // simulate unexpected native restore.
        policy.focusGained();
        check(window.bounds.equals(SCREEN),"Alt+Tab repairs requested fullscreen");
        check(policy.request(false),"exit once");
        policy.settle(true);
        check(window.bounds.equals(NORMAL) && !policy.immersive,"restore original rectangle");
        int before=window.changes;
        policy.focusGained();
        policy.settle(true);
        check(window.changes==before,"normal focus does not enter fullscreen");
        window.state=Frame.MAXIMIZED_BOTH;
        policy.request(true);
        check(window.state==Frame.NORMAL && window.bounds.equals(SCREEN),"non-exclusive fullscreen from maximized");
        policy.request(false);
        policy.settle(true);
        check(window.state==Frame.MAXIMIZED_BOTH,"restore maximized");
        policy.request(true);
        policy.request(false);
        policy.request(true);
        policy.settle(true);
        check(policy.immersive && window.bounds.equals(SCREEN),"rapid toggle follows last explicit request");
        window.state=Frame.ICONIFIED;
        before=window.changes;
        policy.focusGained();
        check(window.changes==before,"no force-restore minimized window");
        Fake animated = new Fake();
        var transition = new BorderlessPresentation.Geometry(animated);
        long t = 1_000_000_000L;
        transition.request(true,true,t,false);
        check(transition.animating() && animated.bounds.equals(NORMAL),"animation starts at floating rect");
        transition.advance(t+100_000_000L);
        check(!animated.bounds.equals(NORMAL) && !animated.bounds.equals(SCREEN),"intermediate animated bounds");
        Rectangle middle=new Rectangle(animated.bounds);
        transition.focusGained();
        transition.settle(true);
        check(animated.bounds.equals(middle),"no focus/settle jump during animation");
        transition.rememberFloating();
        check(transition.floatingBounds.equals(NORMAL),"animation never overwrites floating bounds");
        transition.request(false,true,t+100_000_000L,false);
        check(animated.bounds.equals(middle) && transition.animating(),"reverse from current bounds");
        transition.advance(t+500_000_000L);
        transition.settle(true);
        check(animated.bounds.equals(NORMAL)&&!transition.immersive,"animated restoration exact");
        transition.request(true,true,t+600_000_000L,false);
        transition.advance(t+900_000_000L);
        check(animated.bounds.equals(SCREEN)&&!transition.animating(),"animated fullscreen exact");
        transition.request(false,true,t+1_000_000_000L,false);
        transition.request(false,false,t+1_050_000_000L,false);
        check(animated.bounds.equals(NORMAL)&&!transition.animating(),"disable animation during restore");
        transition.settle(true);
        animated.state=Frame.NORMAL;
        transition.request(true,true,t+2_000_000_000L,true);
        check(!transition.animating()&&animated.bounds.equals(SCREEN),"maximized hint preserves native placement");
        transition.request(false,true,t+2_400_000_000L,false);
        transition.settle(true);
        check(animated.state==Frame.MAXIMIZED_BOTH,"restore native maximized");
        Fake desktop = new Fake();
        var maximize = new BorderlessPresentation.Geometry(desktop);
        maximize.toggleMaximized(true,t);
        check(maximize.animating() && desktop.state==Frame.NORMAL,"maximize starts animated");
        maximize.advance(t+500_000_000L);
        maximize.settle(true);
        check(desktop.state==Frame.MAXIMIZED_BOTH && desktop.bounds.equals(desktop.workArea()),"maximize respects taskbar and native state");
        maximize.toggleMaximized(true,t+600_000_000L);
        check(maximize.animating() && desktop.state==Frame.NORMAL,"restore starts animated");
        maximize.advance(t+1_000_000_000L);
        maximize.settle(true);
        check(desktop.bounds.equals(NORMAL),"maximize restores original floating bounds");
        maximize.toggleMaximized(true,t+1_100_000_000L);
        maximize.advance(t+1_200_000_000L);
        maximize.request(true,true,t+1_200_000_000L,false);
        check(maximize.immersive && maximize.restoreMaximized && desktop.bounds.equals(SCREEN),"immersive interrupts maximize, preserving intended placement");
        maximize.request(false,true,t+1_600_000_000L,false);
        maximize.settle(true);
        check(desktop.state==Frame.MAXIMIZED_BOTH,"immersive restores pending maximized placement");
        System.out.println("PASS: explicit routing, Alt+Tab repair, normal/maximized restoration, rapid toggle, secondary monitor, minimized, animated bounds, reverse, motion off.");
    }
}
