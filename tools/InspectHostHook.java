import dev.arglasses.compat.HookShape;
import java.util.zip.ZipFile;

/** 逐项校验维护者已经审查的宿主方法。输出供启动期钩子配置使用。 */
public final class InspectHostHook {
    public static void main(String[] paths) throws Exception {
        for (String line : java.nio.file.Files.readAllLines(java.nio.file.Path.of(paths[0]))) {
            String[] spec=line.split(" ");
            try (var zip=new ZipFile(spec[4])) {
                var entry=zip.getEntry(spec[2].replace('.','/')+".class");
                try (var stream=zip.getInputStream(entry)) {
                    System.out.println(String.join(" ",spec[0],spec[1],spec[2],spec[3],
                            HookShape.signature(stream.readAllBytes(),spec[3])));
                }
            }
        }
    }
}
