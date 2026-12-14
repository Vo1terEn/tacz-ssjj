import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipFile;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.InsnList;
import org.objectweb.asm.tree.MethodInsnNode;
import org.objectweb.asm.tree.VarInsnNode;
import org.objectweb.asm.tree.analysis.Analyzer;
import org.objectweb.asm.tree.analysis.BasicVerifier;

final class PatchFrame {
    private static final String PLANNER = "cn/judgfire/WorldScenePlan";
    private static final String RENDER_TYPE = "cn/judgfire/WorldFlameRenderType";
    private static final String BOUNDARY = RENDER_TYPE + "$WorldFrameBoundary";
    private static final String EVENT = "net/minecraftforge/client/event/RenderLevelStageEvent";

    public static void main(String[] args) throws Exception {
        Path output = Path.of(args[2]);
        try (var base = new ZipFile(args[0]); var replacement = new ZipFile(args[1])) {
            String plan = PLANNER + ".class";
            String boundary = BOUNDARY + ".class";
            var node = new ClassNode();
            try (var stream = base.getInputStream(base.getEntry(boundary))) {
                new ClassReader(stream).accept(node, 0);
            }
            int count = 0;
            for (var method : node.methods) {
                if (!method.name.equals("beginNativeWorldFrame") || !method.desc.equals("(L" + EVENT + ";)V")) continue;
                for (var instruction : method.instructions.toArray()) {
                    if (instruction instanceof FieldInsnNode store && store.getOpcode() == Opcodes.PUTSTATIC
                        && store.owner.equals(RENDER_TYPE) && store.name.equals("frame") && store.desc.equals("J")) {
                        var additions = new InsnList();
                        additions.add(new VarInsnNode(Opcodes.ALOAD, 0));
                        additions.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, EVENT, "getPartialTick", "()F", false));
                        additions.add(new MethodInsnNode(Opcodes.INVOKESTATIC, PLANNER, "capturePartialTick", "(F)V", false));
                        method.instructions.insert(store, additions);
                        count++;
                    }
                }
                new Analyzer<>(new BasicVerifier()).analyze(node.name, method);
            }
            if (count != 1) throw new IllegalStateException("Expected a single released frame count update, found " + count);
            var writer = new ClassWriter(0);
            node.accept(writer);
            Files.createDirectories(output.resolve(plan).getParent());
            try (var stream = replacement.getInputStream(replacement.getEntry(plan))) {
                Files.write(output.resolve(plan), stream.readAllBytes());
            }
            Files.write(output.resolve(boundary), writer.toByteArray());
            System.out.println("Verified injection after the existing AFTER_PARTICLES frame increment");
        }
    }
}
