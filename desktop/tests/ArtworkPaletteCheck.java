package com.example.nickbar.desktop;
import java.awt.Color;
import java.awt.image.BufferedImage;

public class ArtworkPaletteCheck {
    static BufferedImage solid(int color) {
        var im = new BufferedImage(48,48,BufferedImage.TYPE_INT_ARGB);
        for(int x=0;x<48;x++) for(int y=0;y<48;y++) im.setRGB(x,y,color);
        return im;
    }
    static double contrast(int a, int b) {
        double l1=ArtworkPalette.luminance(a), l2=ArtworkPalette.luminance(b);
        return (Math.max(l1,l2)+.05)/(Math.min(l1,l2)+.05);
    }
    static void check(boolean c, String message) { if(!c) throw new AssertionError(message); }
    static float hue(int c){return Color.RGBtoHSB(c>>16&255,c>>8&255,c&255,null)[0];}
    static float hueDistance(float a,float b){float d=Math.abs(a-b);return Math.min(d,1-d);}
    static void readability(ArtworkPalette p){
        for(int background:new int[]{p.background(),p.surface()})
            for(int color:new int[]{p.primary(),p.secondary(),p.foreground(),p.muted()})
                check(contrast(background,color)>=4.5,"insufficient text contrast "+Integer.toHexString(color));
    }
    public static void main(String[] args){
        for(int i=0;i<360;i+=5){
            int color=Color.HSBtoRGB(i/360f,.95f,.90f);
            var palette=ArtworkPalette.from(solid(color));
            check(hueDistance(hue(color),hue(palette.primary()))<.015f,"hue lost");
            readability(palette);
        }
        for(int color:new int[]{0xff000000,0xffffffff,0xff818181}){
            var p=ArtworkPalette.from(solid(color));
            check((p.primary()&255)==((p.primary()>>16)&255),"neutral cover should remain neutral");
            readability(p);
        }
        check(ArtworkPalette.from(solid(0x00000000))==null,"transparent artwork must fall back to app theme");
        var mixed=solid(0xfffa2828);
        for(int x=0;x<16;x++)for(int y=0;y<48;y++)mixed.setRGB(x,y,0xff2049fb);
        var p=ArtworkPalette.from(mixed);
        check(hueDistance(hue(p.primary()),0f)<.06f,"red majority lost");
        check(hueDistance(hue(p.secondary()),.65f)<.10f,"blue secondary lost");
        readability(p);
        System.out.println("ArtworkPaletteCheck passed: 72 hues, monochrome, transparency, mixed artwork and contrast.");
    }
}
