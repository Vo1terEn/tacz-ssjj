import java.io.StringWriter;
import java.io.PrintWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.zip.ZipFile;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.MethodNode;
import org.objectweb.asm.tree.analysis.Analyzer;
import org.objectweb.asm.tree.analysis.BasicVerifier;
import org.objectweb.asm.util.Textifier;
import org.objectweb.asm.util.TraceMethodVisitor;

/** Replace two remapped methods while checking every other baseline method for equality. */
public final class ReplaceMethods {
    static ClassNode read(ZipFile jar, String name) throws Exception {
        ClassNode node = new ClassNode();
        new ClassReader(jar.getInputStream(jar.getEntry(name)).readAllBytes()).accept(node, 0);
        return node;
    }
    static String code(MethodNode method) {
        Textifier text = new Textifier();
        method.accept(new TraceMethodVisitor(text));
        StringWriter result = new StringWriter();
        text.print(new PrintWriter(result));
        return result.toString();
    }
    public static void main(String[] args) throws Exception {
        try (ZipFile baseline = new ZipFile(args[0]); ZipFile candidate = new ZipFile(args[1])) {
            for (String[] target : List.of(new String[] {"BarrierHealth", "readHealth"},
                                          new String[] {"EnergyAttributes", "value"})) {
                String entry = "cn/judgfire/" + target[0] + ".class";
                ClassNode original = read(baseline, entry);
                ClassNode compiled = read(candidate, entry);
                MethodNode replacement = compiled.methods.stream().filter(m -> m.name.equals(target[1]))
                    .findFirst().orElseThrow();
                int index = -1;
                for (int i = 0; i < original.methods.size(); i++)
                    if (original.methods.get(i).name.equals(target[1])
                        && original.methods.get(i).desc.equals(replacement.desc)) index = i;
                if (index < 0) throw new AssertionError("Missing target " + entry);
                original.methods.set(index, replacement);
                new Analyzer<>(new BasicVerifier()).analyze(original.name, replacement);
                ClassWriter writer = new ClassWriter(0);
                original.accept(writer);
                byte[] bytes = writer.toByteArray();
                ClassNode output = new ClassNode();
                new ClassReader(bytes).accept(output, 0);
                ClassNode before = read(baseline, entry);
                if (before.methods.size() != output.methods.size()) throw new AssertionError("Method table changed");
                for (int i = 0; i < before.methods.size(); i++) {
                    MethodNode old = before.methods.get(i), current = output.methods.get(i);
                    if (!old.name.equals(current.name) || !old.desc.equals(current.desc))
                        throw new AssertionError("Method signature changed");
                    if (i != index && !code(old).equals(code(current)))
                        throw new AssertionError("Unrelated method changed " + old.name);
                }
                Path path = Path.of(args[2]).resolve(entry);
                Files.createDirectories(path.getParent());
                Files.write(path, bytes);
                System.out.println("PASS " + entry + " only " + target[1] + " replaced");
            }
        }
    }
}
