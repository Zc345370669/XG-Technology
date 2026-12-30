package dev.arglasses.warehouse;

import com.mojang.logging.LogUtils;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

/**
 * 主线程串行追加。首段始终充当恢复标记，后续段只在新事务开始前创建。
 * 不截断未结清记录，不依据 APPLIED 猜测区块与玩家文件的实际刷盘顺序。
 */
final class WarehouseSegments {
    static final long LIMIT=64L*1024*1024;
    private final Path root;
    private Path active;
    private int number;
    private final long limit;
    private final String session=UUID.randomUUID().toString();

    WarehouseSegments(Path file,long limit) {
        root=file.toAbsolutePath();
        this.limit=limit;
    }

    private List<Path> parts() throws IOException {
        try (var paths=Files.list(root.getParent())) {
            return paths.filter(p->p.getFileName().toString().startsWith(root.getFileName()+".part-")).sorted().toList();
        }
    }

    List<Path> unfinished() throws IOException {
        var parts=parts();
        if (Files.notExists(root) && parts.isEmpty()) return List.of();
        var all=new java.util.ArrayList<Path>();
        all.add(root);
        for (int i=0;i<parts.size();i++) {
            var expected = root.getFileName()+".part-"+String.format(java.util.Locale.ROOT,"%08d",i+1);
            if (!parts.get(i).getFileName().toString().equals(expected)) throw new IOException("Warehouse segment sequence");
            all.add(parts.get(i));
        }
        return List.copyOf(all);
    }

    /** 完整回滚和未获写入许可的交易可直接归档。 */
    boolean reconcile() {
        try {
            var paths=unfinished();
            if (paths.isEmpty()) return true;
            if (!WarehouseReconciliation.read(paths).empty()) return false;
            archive("reconciled");
            return true;
        } catch (IOException | RuntimeException failure) { return false; }
    }

    void open() throws IOException {
        number=0;
        create(root);
    }

    private void create(Path path) throws IOException {
        try (var channel=FileChannel.open(path,StandardOpenOption.CREATE_NEW,StandardOpenOption.WRITE)) {
            write(channel,("XG Storage v4\n"+Instant.now()+"\n"+session+"\n").getBytes(StandardCharsets.UTF_8));
        }
        active=path;
    }

    private static void write(FileChannel channel,byte[] bytes) throws IOException {
        var data=ByteBuffer.wrap(bytes);
        while (data.hasRemaining()) channel.write(data);
        channel.force(true);
    }

    void prepare(String intent) throws IOException {
        var bytes=intent.getBytes(StandardCharsets.UTF_8);
        // 留足本笔终态，单笔超限在触碰库存前拒绝。
        if (bytes.length+192L>limit) throw new IOException("Warehouse transaction exceeds segment capacity");
        if (Files.size(active)+bytes.length+96L>limit)
            create(root.resolveSibling(root.getFileName()+".part-"+String.format(java.util.Locale.ROOT,"%08d",++number)));
        append(bytes);
    }

    void append(byte[] bytes) throws IOException {
        try (var channel=FileChannel.open(active,StandardOpenOption.WRITE,StandardOpenOption.APPEND,LinkOption.NOFOLLOW_LINKS)) {
            write(channel,bytes);
        }
    }

    /** 首段先改名。中途退出时孤段仍会锁住写入，人工确认的档案从不参与清理。 */
    void archive(String reason) throws IOException {
        var segments=parts();
        String prefix=root.getFileName()+"."+reason+"-"+UUID.randomUUID();
        if (!Files.notExists(root)) Files.move(root,root.resolveSibling(prefix));
        for (var path:segments) Files.move(path,root.resolveSibling(prefix+"-"+path.getFileName()));
        active=null;
        prune();
    }

    private void prune() {
        long cutoff=Instant.now().minus(7,ChronoUnit.DAYS).toEpochMilli();
        String start=root.getFileName()+".closed-";
        try (var paths=Files.list(root.getParent())) {
            for (var path:paths.filter(p->p.getFileName().toString().startsWith(start)).toList()) {
                var suffix=path.getFileName().toString().substring(start.length());
                if (suffix.matches("[a-f0-9-]{36}(-"+java.util.regex.Pattern.quote(root.getFileName().toString())+"\\.part-[0-9]{8})?")
                        && Files.isRegularFile(path,LinkOption.NOFOLLOW_LINKS)
                        && Files.getLastModifiedTime(path).toMillis()<cutoff) Files.deleteIfExists(path);
            }
        } catch (IOException | RuntimeException error) {
            LogUtils.getLogger().warn("Warehouse archive cleanup deferred",error);
        }
    }
}
