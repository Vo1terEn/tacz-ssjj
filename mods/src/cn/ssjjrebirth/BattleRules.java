package cn.ssjjrebirth;

import com.google.gson.Gson;
import java.io.IOException;
import java.util.List;
import net.minecraft.server.level.ServerLevel;

/** Minecraft tuning values in a world-overridable data file, separate from the source animation keys. */
record BattleRules(int map, List<Form> forms) {
    record Form(String source, float hp, float damage, double moveSpeed, int rest, List<Move> attacks) {}

    static BattleRules read(ServerLevel level) {
        var id=Rebirth.id("rebirth/battle.json");
        try (var reader=level.getServer().getResourceManager().openAsReader(id)) {
            var data=new Gson().fromJson(reader,BattleRules.class);
            if (data.map!=106004 || data.forms.size()!=3) throw new IOException("Expected all 106004 forms");
            for (int i=0;i<3;i++) {
                int phase=i+1;
                Form f=data.forms.get(i);
                if (!("rpg_1060040"+(i+1)).equals(f.source) || !(f.hp>0 && f.hp<100000000)
                    || !(f.damage>0 && f.damage<10000) || !(f.moveSpeed>0 && f.moveSpeed<1)
                    || f.rest<0 || f.rest>600 || f.attacks.isEmpty()
                    || f.attacks.stream().anyMatch(m -> m==null || m.form!=phase || m==Move.SHATTER))
                    throw new IOException("Invalid form "+(i+1));
            }
            return data;
        } catch (IOException e) { throw new IllegalStateException("Cannot load "+id,e); }
    }
}
