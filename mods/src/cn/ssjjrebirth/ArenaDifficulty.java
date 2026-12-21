package cn.ssjjrebirth;

import net.minecraft.network.chat.Component;

/** The four map-6005 IDs and ranks come from rpg_map_level_difficulty_client.
 * Factors apply to the local balance sheet, not the host world's Difficulty. */
public enum ArenaDifficulty {
    NORMAL(60061,50,1f,1f),
    HARD(60062,55,1.5f,1.25f),
    NIGHTMARE(60063,60,2f,1.5f),
    EXPERT(60064,60,3f,2f);

    public final int id,rank;
    public final float health,attack;
    private static final ArenaDifficulty[] LEVELS=values();

    ArenaDifficulty(int id,int rank,float health,float attack) {
        this.id=id;
        this.rank=rank;
        this.health=health;
        this.attack=attack;
    }
    public static ArenaDifficulty byId(int id) {
        for (var option:LEVELS) if (option.id==id) return option;
        return NORMAL;
    }
    public Component label() { return Component.translatable("rebirth.difficulty."+id); }
    public static String factor(float value) {
        return (value==(int)value ? Integer.toString((int)value) : Float.toString(value))+"×";
    }
}
