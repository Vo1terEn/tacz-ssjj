package cn.ssjjrebirth;

import net.minecraft.util.Mth;

/** Source clips are 30 fps. Impact and duration are server ticks (20 Hz).
 * A held loop can stretch, its entry and exit still use the authored frames. */
public enum Move {
    IDLE(0,0,0,"idle1"), RUN(0,0,0,"run"), WALK(0,0,0,"walk"),
    DEFEAT(0,0,41,"head"), TRANSFER(0,0,0,"run"),
    // 00:19..00:38. Rain, horizontal blade, leap, paired vertical blades.
    RAIN(1,23,67,"skill3"), HORIZONTAL(1,45,67,"skill4"),
    VAULT(1,55,64,"skill_start1","skill_loop1","skill_end1"),
    VERTICAL(1,33,56,"skill_start2","skill_loop2","skill_end2"),
    // boss2-1 01:00..02:01. Two shield windows, only the second follows the floor pulse.
    SHELL(2,23,52,"legs_attack"),
    LINK(2,68,332,"skill_start","skill_loop","skill_end"),
    RING(2,76,144,"skill3"),
    SHIELD(2,40,227,"skill_start2","skill_loop2","skill_end2"),
    SHATTER(2,0,18,"skill_end2"),
    // 02:39..03:45. Red arm blade, rising columns, spears and fireballs.
    CLEAVE(3,24,47,"legs_attack"),
    PRISM(3,178,256,"skill_start","skill_loop","skill_end"),
    SPEARS(3,31,148,"skill"), FIREBALL(3,26,269,"skill2");

    public final int form, impact, length;
    private final String[] clips;
    Move(int form,int impact,int length,String... clips) {
        this.form=form;
        this.impact=impact;
        this.length=length;
        this.clips=clips;
    }

    public boolean skill() { return form!=0; }
    public record Frame(String clip,float fraction) {}

    public Frame frame(float tick,int phase) {
        tick=Math.max(0,tick);
        if (clips.length==1) {
            if (length==0) {
                int period=switch(this) {
                    case RUN, TRANSFER -> phase==1 ? 12 : phase==2 ? 20 : 13;
                    case WALK -> phase==1 ? 24 : phase==2 ? 20 : 27;
                    default -> phase==1 ? 33 : phase==2 ? 40 : 34;
                };
                return new Frame(clips[0],(tick%period)/period);
            }
            if (this==FIREBALL) tick%=54;
            if (this==SPEARS && tick>=40) tick-=40;
            int duration=switch(this) {
                case HORIZONTAL -> 60;
                case SHELL -> 43;
                case RING -> 94;
                case SPEARS -> 47;
                case FIREBALL -> 54;
                case SHATTER -> 10;
                default -> length;
            };
            return new Frame(clips[0],Mth.clamp(tick/duration,0,1));
        }
        int wind=switch(this) {
            case VAULT,SHIELD -> 40;
            case VERTICAL -> 1;
            case LINK -> 65;
            default -> 20;
        };
        int finish=switch(this) {
            case VAULT -> 3;
            case VERTICAL -> 25;
            case SHIELD -> 10;
            case PRISM -> 75;
            default -> 14;
        };
        int period=switch(this) {
            case VAULT -> 10;
            case SHIELD -> 12;
            default -> 20;
        };
        if (tick<wind) return new Frame(clips[0],tick/wind);
        if (tick<length-finish) return new Frame(clips[1],((tick-wind)%period)/period);
        return new Frame(clips[2],Mth.clamp((tick-length+finish)/finish,0,1));
    }
}
