import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipFile;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.VarInsnNode;

/** Keep the pinned baseline's stone and Ares calculations. The immediately
 * following zero-damage branch consumes hits handled by the raid. */
public final class PatchRebirthDamage implements Opcodes {
    public static void main(String[] args) throws Exception {
        var owner = "cn/fusionarsenal/CreativeDamage";
        var pair = "Lnet/minecraft/world/entity/LivingEntity;Lnet/minecraft/world/damagesource/DamageSource;";
        var node = new ClassNode();
        try (var jar = new ZipFile(args[0])) {
            new ClassReader(jar.getInputStream(jar.getEntry(owner + ".class"))).accept(node, 0);
        }
        var method = node.methods.stream()
            .filter(m -> m.name.equals("settle") && m.desc.equals("(" + pair + "FDZ)Z")).findFirst().orElseThrow();
        int matches = 0;
        for (var ins : method.instructions.toArray()) {
            if (!(ins instanceof MethodInsnNode call) || call.getOpcode()!=INVOKESTATIC
                || !call.owner.equals("cn/judgfire/BarrierHealth") || !call.name.equals("defendDirect")
                || !call.desc.equals("(" + pair + "FZ)F")) continue;
            var hook = new InsnList();
            hook.add(new VarInsnNode(ALOAD, 0));
            hook.add(new VarInsnNode(ALOAD, 1));
            hook.add(new MethodInsnNode(INVOKESTATIC, "cn/ssjjrebirth/Agent", "routeDirect", "(F" + pair + ")F", false));
            method.instructions.insert(call, hook);
            matches++;
        }
        if (matches!=1) throw new IllegalStateException("Unexpected direct damage hooks: " + matches);
        var writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        node.accept(writer);
        var output = Path.of(args[1]);
        Files.createDirectories(output.getParent());
        Files.write(output, writer.toByteArray());
    }
}
