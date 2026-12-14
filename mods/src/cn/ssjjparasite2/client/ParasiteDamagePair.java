package cn.ssjjparasite2.client;

import com.tacz.guns.entity.EntityKineticBullet;
import com.tacz.guns.resource.pojo.data.gun.ExtraDamage.DistanceDamagePair;

public final class ParasiteDamagePair {
    private ParasiteDamagePair() {}

    public static DistanceDamagePair forProjectile(DistanceDamagePair pair, EntityKineticBullet bullet) {
        var gunId = bullet.getGunId();
        if (!ParasiteScopes.family(gunId)) return pair;

        float original = pair.getDamage();
        float adjusted = ParasiteCannon.damage(original, gunId, bullet.getPersistentData());
        if (Float.floatToIntBits(adjusted) == Float.floatToIntBits(original)) return pair;

        // The original distance pair can be shared by multiple projectiles.
        return new DistanceDamagePair(pair.getDistance(), adjusted);
    }
}
