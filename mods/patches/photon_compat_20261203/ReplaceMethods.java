import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.function.Predicate;
import java.util.zip.ZipFile;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.analysis.Analyzer;
import org.objectweb.asm.tree.analysis.BasicVerifier;

final class ReplaceMethods {
    static final String EFFECT_RENDER = "(Lcom/mojang/blaze3d/vertex/PoseStack;IF)V";
    static final String DEFINITION = "Lcn/punishmenteye/MuzzleGeometry$Definition;";
    static final String GEO_RENDER = "(Lcn/punishmenteye/MuzzleGeometry$Pass;Lcom/mojang/blaze3d/vertex/PoseStack;Lcom/mojang/blaze3d/vertex/VertexConsumer;FI)V";
    static final String SKIN_LOOKUP = "(Lcn/judgfire/SkinWorldFlames$Material;Z)Lnet/minecraft/client/renderer/RenderType;";

    private static ClassNode read(ZipFile jar, String filename) throws IOException {
        var node = new ClassNode();
        try (var input = jar.getInputStream(jar.getEntry(filename))) {
            new ClassReader(input).accept(node, 0);
        }
        return node;
    }

    private static void patch(ZipFile baseline, ZipFile candidate, Path output, String owner,
                              Predicate<MethodNode> selection, int count) throws Exception {
        String filename = owner + ".class";
        var original = read(baseline, filename);
        var replacement = read(candidate, filename);
        List<MethodNode> modified = replacement.methods.stream().filter(selection).toList();
        long removed = original.methods.stream().filter(selection).count();
        if (removed != count || modified.size() != count) {
            throw new IllegalStateException("Unexpected method count in " + owner + ": " + removed + " / " + modified.size());
        }
        for (MethodNode method : modified) {
            new Analyzer<>(new BasicVerifier()).analyze(owner, method);
        }
        original.methods.removeIf(selection);
        original.methods.addAll(modified);
        var writer = new ClassWriter(0);
        original.accept(writer);
        Path target = output.resolve(filename);
        Files.createDirectories(target.getParent());
        Files.write(target, writer.toByteArray());
        System.out.println(owner + " replaced " + modified.stream().map(m -> m.name + m.desc).toList());
    }

    public static void main(String[] args) throws Exception {
        try (var baseline = new ZipFile(args[0]); var compiled = new ZipFile(args[1])) {
            Path output = Path.of(args[2]);
            patch(baseline, compiled, output, "cn/punishmenteye/MuzzleVisuals",
                method -> method.name.equals("renderEffects") && method.desc.equals(EFFECT_RENDER), 1);
            patch(baseline, compiled, output, "cn/punishmenteye/SkinVisuals",
                method -> method.name.equals("renderEffects") && method.desc.equals("(" + DEFINITION + EFFECT_RENDER.substring(1)), 1);
            patch(baseline, compiled, output, "cn/punishmenteye/MuzzleGeometry",
                method -> method.name.equals("render") && method.desc.equals(GEO_RENDER), 1);
            patch(baseline, compiled, output, "cn/judgfire/SkinWorldRenderType",
                method -> method.name.equals("get") && method.desc.equals(SKIN_LOOKUP) || method.name.startsWith("lambda$get$"), 7);
        }
    }
}
