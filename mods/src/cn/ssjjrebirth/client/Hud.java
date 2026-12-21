package cn.ssjjrebirth.client;

import cn.ssjjrebirth.Agent;
import cn.ssjjrebirth.RebirthMap;
import com.mojang.blaze3d.systems.RenderSystem;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraftforge.client.event.CustomizeGuiOverlayEvent;

/** Layout in original 822 x 157 UI pixels, with a GUI-scale-independent width. */
final class Hud {
    private static final Map<String,ResourceLocation> ART=new HashMap<>();
    private static UUID last;
    private static float first,damageTrail,lastDraw;
    private static int form;

    static void clear() {
        ART.clear();
        last=null;
    }

    private static ResourceLocation art(String name) {
        return ART.computeIfAbsent(name,s -> Scene.texture("textures/rebirth/hud/"+s));
    }

    private static void image(GuiGraphics g,String name,int x,int y,int w,int h) {
        g.blit(art(name),x,y,0,0,w,h,w,h);
    }

    private static void fill(GuiGraphics g,String name,int x,int y,int w,int h,float pct) {
        if (pct>0) g.blit(art(name),x,y,0f,0f,Math.round(w*pct),h,w,h);
    }

    private static void text(GuiGraphics g,Component label,int x,int y,float size,int colour,boolean centre) {
        var font=Minecraft.getInstance().font;
        g.pose().pushPose();
        g.pose().translate(x,y,2);
        g.pose().scale(size,size,1);
        g.drawString(font,label,centre?-font.width(label)/2:0,0,colour,true);
        g.pose().popPose();
    }

    static void draw(CustomizeGuiOverlayEvent.BossEventProgress event,int phase,Agent actor) {
        var mc=Minecraft.getInstance();
        var bar=event.getBossEvent();
        var g=event.getGuiGraphics();
        float now=mc.gui.getGuiTicks()+event.getPartialTick();
        float progress=Mth.clamp(bar.getProgress(),0,1);
        if (!bar.getId().equals(last) || phase!=form || now+1<lastDraw || now-lastDraw>100) {
            last=bar.getId();
            form=phase;
            first=now;
            damageTrail=progress;
            lastDraw=now;
        }
        float age=now-first;
        damageTrail=Math.max(progress,damageTrail-.011f*Math.max(0,now-lastDraw));
        lastDraw=now;
        float scale=Mth.clamp(g.guiWidth()*.48f,Math.min(274,g.guiWidth()*.82f),490)/822;
        int y=Math.max(2,event.getY()-7);
        event.setIncrement((int)(scale*201)+3);
        g.pose().pushPose();
        g.pose().translate((g.guiWidth()-scale*822)*.5f,y,0);
        g.pose().scale(scale,scale,1);
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        image(g,"bosshpbg_green",0,0,822,157);
        fill(g,"bosshp_master",99,123,704,22,damageTrail);
        fill(g,"bosshp_red",99,123,704,22,progress);
        if (progress>.01f) image(g,"bosshpshadow",91+Math.round(704*progress),123,12,22);
        image(g,"p"+phase,26,-6,120,145);
        image(g,"bossrebirthlvl_0",165,72,85,21);
        if (actor!=null && actor.shield()>0) {
            image(g,"bossshieldbg",91,145,696,10);
            fill(g,"bossshieldimage",95,145,689,10,actor.shield());
        }
        text(g,bar.getName(),207,97,2.35f,0xfff48962,false);
        text(g,Component.translatable("rebirth.mechanical"),500,99,2,0xffc4d4dc,false);
        text(g,Component.literal(Integer.toString(Mth.ceil(progress*100))),744,103,2,0xffffffff,true);
        text(g,Component.translatable("rebirth.round",phase),410,20,2.35f,0xffc8e4ff,true);
        if (phase==3 && actor!=null && (actor.layers()!=0 || actor.orbProtected())) {
            var status=Component.empty();
            if (actor.layers()>0) {
                var pads=new StringBuilder();
                for (var room:cn.ssjjrebirth.Chamber.values()) if ((room.flag&actor.doors())!=0) {
                    if (!pads.isEmpty()) pads.append(" ");
                    pads.append("0").append(room.number);
                }
                status.append(Component.translatable("rebirth.trials.status",pads.toString(),actor.reduction()));
            }
            if (actor.orbProtected()) {
                if (actor.layers()!=0) status.append("    ");
                status.append(Component.translatable("rebirth.orb.protected").withStyle(net.minecraft.ChatFormatting.AQUA));
            }
            int half=mc.font.width(status)+10;
            g.fill(424-half,157,424+half,185,0xc7091523);
            text(g,status,424,162,2,0xffffcb84,true);
        }
        g.pose().popPose();
        if (age<29 && mc.player!=null && RebirthMap.room(phase).contains(mc.player.position())) {
            float opacity=Mth.clamp(Math.min(age/4,(29-age)/6),0,1);
            float s=Math.min(g.guiWidth()*.37f/671, .48f);
            g.pose().pushPose();
            g.pose().translate((g.guiWidth()-671*s)*.5f,g.guiHeight()*.37f-107*s,0);
            g.pose().scale(s,s,1);
            RenderSystem.enableBlend();
            g.setColor(1,1,1,opacity);
            image(g,"bossbattleback",0,0,671,214);
            g.blit(art("bossbattlerollup"),10,9,age*9,0,650,30,1024,30);
            g.blit(art("bossbattlerolldown"),11,174,340-age*9,0,650,30,1024,30);
            image(g,"bossbattle",0,0,671,214);
            g.setColor(1,1,1,1);
            g.pose().popPose();
        }
        RenderSystem.disableBlend();
    }
}
