import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipFile;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.*;

/** Keep the baseline's pooled renderer and feed its already validated visual events to the world pass. */
public final class PatchJudgmentFx implements Opcodes {
    private static final String OWNER = "cn/judgfire/DefaultFlameEffects";
    private static final String BEAM = "cn/judgfire/JudgmentWorldBeam";

    public static void main(String[] args) throws Exception {
        var node = new ClassNode();
        try (var jar = new ZipFile(args[0])) {
            new ClassReader(jar.getInputStream(jar.getEntry(OWNER + ".class"))).accept(node, 0);
        }
        int shot = 0, body = 0, stretch = 0, forward = 0, newest = 0;
        for (var method : node.methods) {
            for (var insn : method.instructions.toArray()) {
                if (method.name.equals("renderDefinitionUnpooled") && insn instanceof MethodInsnNode call) {
                    // The mouth emitters are capped at one. Use the latest live
                    // pulse and leave the hit particle queue in its original order.
                    if (call.owner.equals("java/util/Comparator") && call.name.equals("reversed")
                            && call.getNext() instanceof MethodInsnNode sort && sort.name.equals("sort")) {
                        method.instructions.remove(call);
                        newest++;
                    }
                    if (call.owner.equals("org/joml/Vector3f") && call.name.equals("dot")
                            && call.getNext().getOpcode() == FCONST_0 && call.getNext().getNext().getOpcode() == FCMPG) {
                        method.instructions.insertBefore(call, new VarInsnNode(ALOAD, 2));
                        method.instructions.set(call, new MethodInsnNode(INVOKESTATIC,
                            "cn/judgfire/EndpointProjection", "forwardDot",
                            "(Lorg/joml/Vector3f;Lorg/joml/Vector3f;Lorg/joml/Matrix4f;)F", false));
                        forward++;
                    }
                }
                if (method.name.equals("trace") && insn instanceof FieldInsnNode field
                        && field.getOpcode() == GETSTATIC && field.owner.equals(OWNER) && field.name.equals("LINES")) {
                    var hook = new InsnList();
                    hook.add(new VarInsnNode(ALOAD, 0));
                    hook.add(new FieldInsnNode(GETSTATIC, OWNER, "data", "L"+OWNER+"$Definition;"));
                    hook.add(new MethodInsnNode(INVOKESTATIC, BEAM, "accept",
                        "(Lcn/judgfire/JudgmentFlame$Shot;L"+OWNER+"$Definition;)V", false));
                    method.instructions.insertBefore(insn, hook);
                    shot++;
                }
                if (method.name.equals("bodyOwner") && insn.getOpcode() == IRETURN) {
                    method.instructions.insertBefore(insn, new VarInsnNode(ALOAD, 0));
                    method.instructions.insertBefore(insn, new MethodInsnNode(INVOKESTATIC, BEAM,
                        "rendered", "(ILorg/joml/Matrix4f;)I", false));
                    body++;
                }
                // Only the endpoint placement branch changes. The radial flash shares
                // the same clock and muzzle as the two sheets but never spans the link.
                if (method.name.equals("renderDefinitionUnpooled") && insn instanceof FieldInsnNode field
                        && field.owner.equals(OWNER+"$Emitter") && field.name.equals("mouthOnly")
                        && field.getNext() instanceof JumpInsnNode jump && jump.getOpcode() == IFEQ) {
                    var next = jump.getNext();
                    while (next instanceof VarInsnNode) next = next.getNext();
                    if (!(next instanceof MethodInsnNode get) || !get.name.equals("get")
                            || !(get.getNext().getNext() instanceof MethodInsnNode line)
                            || !line.owner.equals(OWNER+"$MouthParticle") || !line.name.equals("line")) continue;
                    method.instructions.set(insn, new MethodInsnNode(INVOKESTATIC, BEAM, "stretch",
                        "(L"+OWNER+"$Emitter;)Z", false));
                    stretch++;
                }
            }
        }
        if (shot != 1 || body != 1 || stretch != 1 || forward != 1 || newest != 1)
            throw new IllegalStateException("Unexpected Judgment FX sites " + shot + "/" + body + "/" + stretch + "/" + forward + "/" + newest);
        var writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        node.accept(writer);
        var output = Path.of(args[1]);
        Files.createDirectories(output.getParent());
        Files.write(output, writer.toByteArray());
    }
}
