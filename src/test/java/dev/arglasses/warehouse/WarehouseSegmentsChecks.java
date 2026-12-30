package dev.arglasses.warehouse;

import java.nio.file.*;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.util.UUID;

/** 在真实临时文件上验证生产阈值。稀疏文件只测试容量边界，不代表真实库存事务。 */
public final class WarehouseSegmentsChecks {
    static void check(boolean ok) { if (!ok) throw new AssertionError(); }
    public static void main(String[] args) throws Exception {
        Path temp=Files.createTempDirectory("xg-cp8-");
        try {
            Path root=temp.resolve("pending");
            var data=new WarehouseSegments(root,WarehouseSegments.LIMIT);
            check(data.reconcile());
            data.open();
            try (var out=new java.io.RandomAccessFile(root.toFile(),"rw")) { out.setLength(WarehouseSegments.LIMIT-2); }
            data.prepare("boundary");
            Path part=temp.resolve("pending.part-00000001");
            check(Files.size(root)==WarehouseSegments.LIMIT-2 && Files.readString(part).endsWith("boundary"));
            check(!data.reconcile());
            Files.delete(root);
            check(!data.reconcile());
            data.archive("reviewed");
            System.out.println("PASS 64 MiB rotation, original segment retained, orphan segment blocked");
            var old=temp.resolve("pending.closed-"+UUID.randomUUID());
            var reviewed=temp.resolve("pending.reviewed-"+UUID.randomUUID());
            for (Path path:new Path[]{old,reviewed}) Files.setLastModifiedTime(Files.createFile(path),
                    FileTime.from(Instant.now().minusSeconds(8*86400)));
            data.open();
            var id=UUID.randomUUID();
            String intent="PREPARED "+id+" eA==\nSLOT "+id+" eA== 0 e30= e30=\n";
            var crc=new java.util.zip.CRC32C();
            crc.update(intent.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            long checksum=crc.getValue();
            data.prepare(intent+"READY "+id+" "+checksum+"\n");
            data.append(("ROLLED_BACK "+id+" "+checksum+"\n").getBytes(java.nio.charset.StandardCharsets.UTF_8));
            String saved=Files.readString(root);
            Files.writeString(root,saved.replace(" 0 "," 1 "));
            check(!data.reconcile());
            Files.writeString(root,saved);
            check(data.reconcile() && !Files.exists(root) && !Files.exists(old) && Files.exists(reviewed));
            check(data.reconcile());
            System.out.println("PASS CRC, rollback-only archive, idempotence, retention of manual review");
            Files.writeString(root,"XG Storage v2\nlegacy\nmarker\n");
            check(!data.reconcile() && Files.exists(root));
            System.out.println("PASS legacy v2 isolation");
        } finally {
            try(var paths=Files.list(temp)) { for (var p:paths.toList()) Files.deleteIfExists(p); }
            Files.delete(temp);
        }
    }
}
