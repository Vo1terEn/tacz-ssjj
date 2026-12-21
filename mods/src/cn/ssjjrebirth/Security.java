package cn.ssjjrebirth;

import java.util.List;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;

/** Material 7 on SCE objects 1307, 1180, 1399 and 1397 is the red emitter
 * lens. Each pulse travels down its own corridor, never sweeping sideways. */
public final class Security {
    public record Emitter(Vec3 lens,Vec3 wall,int offset) {
        public double cycle(double tick) { return (tick+offset)%80; }
        public boolean active(double tick) { return cycle(tick)<34; }

        public boolean touches(Vec3 feet,long tick) {
            if (!active(tick) || feet.y>lens.y+.105 || feet.y+1.8<lens.y-.105) return false;
            double x=wall.x-lens.x,z=wall.z-lens.z;
            double f=Mth.clamp(((feet.x-lens.x)*x+(feet.z-lens.z)*z)/(x*x+z*z),0,1);
            return Math.abs(feet.x-lens.x-x*f)<.40 && Math.abs(feet.z-lens.z-z*f)<.40;
        }
    }

    public static final List<Emitter> LASERS=List.of(
        new Emitter(new Vec3(-32.10,64.81,-6.86),new Vec3(-32.10,64.81,-47.94),0),
        new Emitter(new Vec3(-28.55,64.81,-10.50),new Vec3(-54.93,64.81,-10.50),40),
        new Emitter(new Vec3(-52.71,64.81,9.86),new Vec3(-52.71,64.81,-12.10),0),
        new Emitter(new Vec3(-56.35,64.81,6.31),new Vec3(-20.08,64.81,6.31),40));

    static void test(ServerPlayer player) {
        if (player.isSpectator() || player.isCreative() || player.getZ()>=18 || player.getY()>65) return;
        for (var beam:LASERS) if (beam.touches(player.position(),player.level().getGameTime())) {
            player.hurt(player.damageSources().magic(),2.5f);
            break;
        }
    }
    private Security() {}
}
