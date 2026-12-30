package dev.arglasses.compat;

import java.security.MessageDigest;
import java.util.Arrays;
import java.util.HexFormat;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;

/** 仅读取当前钩子用到的方法。签名、指令及调用顺序必须匹配，调试信息和其他方法不参与比较。 */
public final class HookShape {
    private HookShape() {}
    public static String signature(byte[] bytes, String selectors) {
        var type = new ClassNode();
        new ClassReader(bytes).accept(type, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
        var names = Arrays.asList(selectors.split(","));
        if (!names.stream().allMatch(name -> type.methods.stream().anyMatch(method -> method.name.equals(name)))) {
            throw new IllegalArgumentException("Missing required method: " + selectors);
        }
        var out = new ClassWriter(0);
        out.visit(Opcodes.V21,type.access,type.name,null,type.superName,type.interfaces.toArray(String[]::new));
        type.methods.stream().filter(m -> names.contains(m.name))
                .sorted(java.util.Comparator.comparing(m -> m.name+m.desc)).forEach(m -> m.accept(out));
        out.visitEnd();
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(out.toByteArray())); }
        catch (java.security.NoSuchAlgorithmException impossible) { throw new IllegalStateException(impossible); }
    }
}
