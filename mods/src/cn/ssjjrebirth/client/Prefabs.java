package cn.ssjjrebirth.client;

import cn.ssjjrebirth.Rebirth;
import java.io.DataInputStream;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import static cn.ssjjrebirth.client.Draw.*;

/** Baked original materials/meshes and normalized, sampled emitter curves.
 * No world entities, global tick handlers or server particle packets. */
final class Prefabs {
    private static final Map<String,Layer[]> BANK=new HashMap<>();
    private static int keys;

    private record Layer(String sheet,int mode,int flags,int count,int cols,int rows,
                         float delay,float life,Vec3 offset,Vec3 velocity,float[] values,float[] mesh) {
        float at(int key,float f,int channel) {
            int i=key*15+channel;
            return Mth.lerp(f,values[i],values[i+15]);
        }
    }

    static void clear() { BANK.clear(); }

    private static Vec3 vector(DataInputStream in) throws IOException {
        return new Vec3(in.readFloat(),in.readFloat(),in.readFloat());
    }

    static void load() {
        if (!BANK.isEmpty()) return;
        try (var in=Scene.data("particles")) {
            if (in.readInt()!=0x46583032) throw new IOException("Particle table");
            keys=Scene.size(in,64);
            int n=Scene.size(in,128);
            var textures=Minecraft.getInstance().getTextureManager();
            for (int j=0;j<n;j++) {
                String name=in.readUTF();
                Layer[] layers=new Layer[Scene.size(in,64)];
                for (int i=0;i<layers.length;i++) {
                    String sheet=in.readUTF();
                    int mode=in.readUnsignedByte(),flags=in.readUnsignedByte(),count=in.readUnsignedByte();
                    int cols=in.readUnsignedByte(),rows=in.readUnsignedByte();
                    float delay=in.readFloat(),life=in.readFloat();
                    Vec3 offset=vector(in),velocity=vector(in);
                    int length=in.readInt();
                    if (length<0 || length>65536 || length%3!=0 || count>8 ||
                        cols<1 || rows<1 || !(life>0)) throw new IOException(name);
                    layers[i]=new Layer((flags&2)!=0?"-"+sheet:sheet,mode,flags,count,cols,rows,
                        delay,life,offset,velocity,Scene.floats(in,keys*15),Scene.floats(in,length*5));
                    textures.preload(Rebirth.id("textures/rebirth/fx/"+sheet+".png"),
                        net.minecraft.Util.backgroundExecutor());
                }
                BANK.put(name,layers);
            }
        } catch (IOException e) {
            clear();
            throw new IllegalStateException("Cannot import 106004 effect data",e);
        }
    }

    /** Transform a prefab from its authored +X direction into a local frame.
     * The vertical vector is supplied separately for rolling swords and waves. */
    static void place(Draw d,String name,Vec3 p,float age,Vec3 forward,Vec3 up,double scale) {
        Vec3 x=forward.normalize();
        if (x.lengthSqr()<.9) x=X;
        Vec3 z=x.cross(up).normalize();
        if (z.lengthSqr()<.9) z=x.cross(Z).normalize();
        basis(d,name,p,age,x.scale(scale),z.cross(x).scale(scale),z.scale(scale),1,false,-1);
    }

    static void at(Draw d,String name,Vec3 p,float age,double scale) {
        basis(d,name,p,age,X.scale(scale),Y.scale(scale),Z.scale(scale),1,false,-1);
    }

    static void line(Draw d,String name,Vec3 a,Vec3 b,float age,float alpha) {
        Vec3 x=b.subtract(a);
        if (x.lengthSqr()<.001) return;
        Vec3 z=x.cross(Y).normalize();
        if (z.lengthSqr()<.5) z=Z;
        basis(d,name,a,age,x,z.cross(x).normalize(),z,alpha,true,-1);
    }

    // boss37_04_guangquan uses a ten-metre lineLink. Reuse its material
    // along short adjoining chords instead of instancing a mesh per particle.
    static void ring(Draw d,Vec3 centre,double radius,float age) {
        load();
        var layer=BANK.get("2/boss37_04_guangquan")[0];
        if (age<0) {
            d.ray(layer.sheet,centre,centre.add(0,5.6,0),1.12,0xffffff,1);
            return;
        }
        int n=Mth.clamp((int)Math.ceil(radius*3.6),16,112);
        Vec3 prev=centre.add(radius,0,0);
        for (int i=1;i<=n;i++) {
            float turn=Mth.TWO_PI*i/n;
            Vec3 next=centre.add(radius*Mth.cos(turn),0,radius*Mth.sin(turn));
            d.ray(layer.sheet,prev,next,.93,0xffffff,1);
            prev=next;
        }
    }

    private static int channel(float v) {
        return Mth.clamp((int)(v*255+.5),0,255);
    }

    static void basis(Draw d,String name,Vec3 p,float age,Vec3 x,Vec3 y,Vec3 z,
                      float alpha,boolean link,int only) {
        tinted(d,name,p,age,x,y,z,alpha,link,only,-1);
    }

    static void tinted(Draw d,String name,Vec3 p,float age,Vec3 x,Vec3 y,Vec3 z,
                       float alpha,boolean link,int only,int tint) {
        if (age<0 || alpha<=0 || (!link && !d.visible(p,12))) return;
        load();
        var layers=BANK.get(name);
        if (layers==null) return;
        boolean distant=p.distanceToSqr(d.eye)>36*36;
        double unit=link?1:Math.max(.001,Math.min(x.length(),z.length()));
        for (int i=0;i<layers.length;i++) {
            if (only>=0 && only!=i) continue;
            Layer l=layers[i];
            float seconds=age*.05f-l.delay;
            if (seconds<0) continue;
            // A subemitter's lifetime starts at its parent impact.
            boolean loop=(l.flags&1)!=0 && (only<0 || name.startsWith("3/"));
            int count=distant ? 1 : l.count;
            for (int j=0;j<count;j++) {
                float time=seconds/l.life-j/(float)count;
                if (time<0) continue;
                if (loop) time-=Mth.floor(time);
                else if (time>=1) {
                    // The tall column stays at its last position until its
                    // separate disappearance clip starts.
                    if (name.equals("3/skill2_nengliangzhu") && l.mode==4) time=1;
                    else continue;
                }
                float sample=time*(keys-1);
                int key=Math.min(keys-2,(int)sample);
                float f=sample-key;
                float a=l.at(key,f,6)*alpha;
                if (a<=.004f) continue;
                float sx=l.at(key,f,0),sy=l.at(key,f,1),sz=l.at(key,f,2);
                if (sx<=.00001 || sy<=.00001) continue;
                int rgb=channel(l.at(key,f,3))<<16 | channel(l.at(key,f,4))<<8 | channel(l.at(key,f,5));
                if (tint>=0) rgb=tint;
                Vec3 off=l.offset.add(l.velocity.scale(time*l.life));
                if (l.mode==4) off=off.add(l.at(key,f,12),l.at(key,f,13),l.at(key,f,14));
                Vec3 centre=p.add(x.scale(off.x)).add(y.scale(off.y)).add(z.scale(off.z));
                int tile=Math.min(l.cols*l.rows-1,(int)(time*l.cols*l.rows));
                if (l.mode==4) {
                    d.mesh(l.sheet,l.mesh,centre,x.scale(sx),y.scale(sy),z.scale(sz),rgb,a,tile,l.cols,l.rows,
                        l.at(key,f,8),l.at(key,f,9),l.at(key,f,10),l.at(key,f,11));
                    continue;
                }
                // A few original flash layers are larger than an entire
                // room. Bound their on-screen contribution, esp. inside them.
                double size=Math.max(sx,sy)*unit;
                if (size>8) a*=Math.min(1,8/size);
                if (size>2 && l.mode!=2) a*=Math.min(1,centre.distanceTo(d.eye)*2/size);
                if (a<.004f) continue;
                float turn=l.at(key,f,7);
                Vec3 right=l.mode==2?x:d.right;
                Vec3 top=l.mode==2?z:d.up;
                float cos=Mth.cos(turn),sin=Mth.sin(turn);
                double half=l.mode==2?.5:unit*.5;
                Vec3 u=right.scale(cos).add(top.scale(sin)).scale(sx*half);
                Vec3 v=top.scale(cos).subtract(right.scale(sin)).scale(sy*half);
                d.face(l.sheet,centre,u,v,rgb,a,tile,l.cols,l.rows);
            }
        }
    }
    private Prefabs() {}
}
