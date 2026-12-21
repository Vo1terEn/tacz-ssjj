package cn.ssjjrebirth.client;

import cn.ssjjrebirth.ArenaDifficulty;
import cn.ssjjrebirth.DifficultyMenu;
import cn.ssjjrebirth.Rebirth;
import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.player.Inventory;
import net.minecraftforge.client.event.RenderLevelStageEvent;
import org.joml.Vector4f;

public final class DifficultyScreen extends AbstractContainerScreen<DifficultyMenu> {
    private static final ArenaDifficulty[] LEVELS=ArenaDifficulty.values();
    private static final int CYAN=0xff75edff, WHITE=0xffedf8ff, MUTED=0xffa8c0ce, GOLD=0xffffbd70;
    private static float labelX,labelY;
    private static boolean visible;
    private int preview=-1;

    public DifficultyScreen(DifficultyMenu menu,Inventory inventory,Component title) {
        super(menu,inventory,title);
        imageWidth=304;
        imageHeight=195;
    }

    private static Component msg(String key,Object... args) {
        return Component.translatable("rebirth.difficulty."+key,args);
    }

    static void locate(RenderLevelStageEvent event) {
        visible=false;
        var mc=Minecraft.getInstance();
        if (mc.screen!=null || mc.options.hideGui || mc.player==null || mc.player.isSpectator()) return;
        var camera=event.getCamera().getPosition();
        if (camera.z>-108.55 || camera.distanceToSqr(DifficultyMenu.SCREEN)>17*17) return;
        var d=DifficultyMenu.SCREEN.add(0,.45,0).subtract(camera);
        var pos=new Vector4f((float)d.x,(float)d.y,(float)d.z,1)
            .mul(event.getPoseStack().last().pose()).mul(event.getProjectionMatrix());
        if (pos.w<=0 || Math.abs(pos.x)>pos.w || Math.abs(pos.y)>pos.w) return;
        labelX=.5f+.5f*pos.x/pos.w;
        labelY=.5f-.5f*pos.y/pos.w;
        visible=true;
    }

    static void prompt(GuiGraphics g) {
        var mc=Minecraft.getInstance();
        if (!visible || !Rebirth.inside(mc.level) || mc.options.hideGui || mc.screen!=null) return;
        var label=msg("prompt");
        int x=Math.round(labelX*g.guiWidth()),y=Math.round(labelY*g.guiHeight()),r=mc.font.width(label)/2+5;
        if (x-r<0 || x+r>g.guiWidth() || y<22) return;
        g.fill(x-r,y-21,x+r,y-6,0xdb061321);
        g.fill(x-r,y-7,x+r,y-6,0xff42badb);
        for (int i=0;i<4;i++) g.fill(x-3+i,y-5+i,x+4-i,y-4+i,CYAN);
        g.drawCenteredString(mc.font,label,x,y-18,CYAN);
    }

    private int selected() { return preview<0 || menu.locked()?menu.selected():preview; }
    private void confirm() {
        if (!menu.locked() && minecraft!=null && minecraft.gameMode!=null)
            minecraft.gameMode.handleInventoryButtonClick(menu.containerId,selected());
    }

    @Override protected void init() {
        super.init();
        for (var option:LEVELS) {
            int i=option.ordinal();
            addRenderableWidget(new Control(12,37+31*i,137,27,option.label(),i,b -> preview=i));
        }
        addRenderableWidget(new Control(160,132,132,25,msg("confirm"),4,b -> confirm()));
        addRenderableWidget(new Control(278,6,19,18,Component.translatable("gui.close"),5,b -> onClose()));
    }

    @Override protected void renderLabels(GuiGraphics g,int mx,int my) {}

    @Override public void render(GuiGraphics g,int mx,int my,float partial) {
        renderBackground(g);
        super.render(g,mx,my,partial);
    }

    @Override protected void renderBg(GuiGraphics g,float partial,int mx,int my) {
        int x=leftPos,y=topPos;
        g.fill(x-3,y-3,x+307,y+198,0x70010912);
        g.fill(x,y,x+304,y+195,0xff416172);
        g.fill(x+1,y+1,x+303,y+194,0xff091725);
        g.fill(x+1,y+1,x+303,y+29,0xff122b40);
        g.fill(x,y,x+304,y+1,0xff53cde3);
        g.fill(x+12,y+10,x+15,y+20,CYAN);
        g.drawString(font,title,x+22,y+11,WHITE,false);
        var current=msg("current",LEVELS[menu.selected()].label());
        g.drawString(font,current,x+268-font.width(current),y+11,CYAN,false);

        var option=LEVELS[selected()];
        g.fill(x+160,y+37,x+292,y+126,0xff102435);
        g.fill(x+160,y+37,x+292,y+38,0xff325670);
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        g.blit(Rebirth.id("textures/rebirth/hud/p1.png"),x+163,y+41,39,47,0,0,120,145,120,145);
        g.drawString(font,option.label(),x+210,y+53,WHITE,false);
        g.drawString(font,"Lv. "+option.rank,x+210,y+67,GOLD,false);
        g.fill(x+169,y+88,x+283,y+89,0xff27475a);
        stat(g,x,y+95,"health",option.health);
        stat(g,x,y+109,"attack",option.attack);
        g.fill(x+12,y+166,x+292,y+167,0xff294155);
        g.drawCenteredString(font,msg(menu.locked()?"locked":"shared"),x+152,y+176,menu.locked()?GOLD:MUTED);
    }

    private void stat(GuiGraphics g,int x,int y,String label,float value) {
        String factor=ArenaDifficulty.factor(value);
        g.drawString(font,msg(label),x+170,y,MUTED,false);
        g.drawString(font,factor,x+282-font.width(factor),y,CYAN,false);
    }

    private final class Control extends Button {
        private final int id;
        Control(int x,int y,int w,int h,Component label,int id,OnPress press) {
            super(DifficultyScreen.this.leftPos+x,DifficultyScreen.this.topPos+y,w,h,label,press,DEFAULT_NARRATION);
            this.id=id;
        }
        @Override protected void renderWidget(GuiGraphics g,int mx,int my,float partial) {
            active=id==5 || !menu.locked();
            int x=getX(),y=getY(),r=x+width,b=y+height;
            boolean over=active && isHoveredOrFocused();
            if (id==5) {
                if (over) g.fill(x,y,r,b,0xff355168);
                for (int i=-4;i<=4;i++) {
                    g.fill(x+9+i,y+9+i,x+10+i,y+10+i,WHITE);
                    g.fill(x+9-i,y+9+i,x+10-i,y+10+i,WHITE);
                }
            } else if (id==4) {
                g.fill(x,y,r,b,active?(over?0xffa1f5ff:0xff55d4eb):0xff243b4b);
                var label=active?getMessage():msg("inbattle");
                g.drawString(font,label,x+(width-font.width(label))/2,y+8,active?0xff061622:MUTED,false);
            } else {
                boolean chosen=selected()==id;
                g.fill(x,y,r,b,chosen?0xff4ed1e9:over?0xff5694ad:0xff233d50);
                g.fill(x+1,y+1,r-1,b-1,chosen?0xff164158:over?0xff18374c:0xff102435);
                if (chosen) g.fill(x,y,x+3,b,CYAN);
                int colour=chosen?CYAN:over?WHITE:MUTED;
                for (int i=0;i<4;i++)
                    g.fill(x+10+i*4,y+16-2*i,x+13+i*4,y+19,i<=id?colour:0xff355163);
                g.drawString(font,getMessage(),x+34,y+9,chosen?WHITE:colour,false);
                if (id==menu.selected()) {
                    var tag=msg("active");
                    g.drawString(font,tag,r-8-font.width(tag),y+9,GOLD,false);
                }
            }
        }
    }
}
