package dev.arglasses.warehouse;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.Instant;
import java.util.Base64;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;
import java.util.zip.CRC32C;

/**
 * 只判定有日志证据的状态。没有 READY 的完整尾段从未授权写入。
 * 已经尝试写入的事务不能从某个存档文件的当前槽值推断为安全重放。
 */
final class WarehouseReconciliation {
    private static final int FOOTPRINT_BYTES = 8 * 1024 * 1024;
    private WarehouseReconciliation() {}

    static WarehouseFootprint read(List<Path> paths) throws IOException {
        var combined = new WarehouseFootprint();
        var transactions = new HashSet<UUID>();
        String session = null;
        for (int i = 0; i < paths.size(); i++) {
            Path file = paths.get(i);
            if (!Files.isRegularFile(file, LinkOption.NOFOLLOW_LINKS)
                    || Files.size(file)>WarehouseSegments.LIMIT || !hasNewline(file))
                throw new IOException("Warehouse segment is incomplete");
            try (var in = Files.newBufferedReader(file)) {
                String version=in.readLine();
                boolean verifiedReady="XG Storage v4".equals(version);
                if (!verifiedReady && !"XG Storage v3".equals(version)) throw new IOException("Legacy warehouse journal");
                Instant.parse(in.readLine());
                String actual = UUID.fromString(in.readLine()).toString();
                if (session == null) session = actual;
                if (!session.equals(actual)) throw new IOException("Journal session mismatch");
                String line = in.readLine();
                while (line != null) {
                    String[] header = line.split(" ");
                    if (header.length!=3 || !header[0].equals("PREPARED")) throw new IOException("Invalid intent");
                    var id=UUID.fromString(header[1]);
                    if (!transactions.add(id)) throw new IOException("Repeated transaction " + id);
                    String operation=decode(header[2]);
                    int slots=0;
                    boolean identified=true;
                    var touched=new WarehouseFootprint();
                    var crc=new CRC32C();
                    update(crc,line);
                    while ((line=in.readLine())!=null && line.startsWith("SLOT "+id+" ")) {
                        var fields=line.split(" ");
                        if (fields.length!=6 || Integer.parseInt(fields[3])<0) throw new IOException("Malformed slot");
                        identified &= touched.add(decode(fields[2]));
                        decode(fields[4]);
                        decode(fields[5]);
                        update(crc,line);
                        slots++;
                    }
                    if (line==null && i==paths.size()-1) break;
                    String ready="READY "+id;
                    if (verifiedReady) ready+=" "+crc.getValue();
                    if (slots==0 || !ready.equals(line)) throw new IOException("Malformed READY");
                    if (!verifiedReady) update(crc,line);
                    line=in.readLine();
                    if (line==null && (!verifiedReady || i<paths.size()-1)) throw new IOException("Unverified last transaction");
                    if (line!=null) {
                        var result=line.split(" ");
                        if (result.length!=3 || !result[1].equals(id.toString())
                                || !result[2].equals(Long.toString(crc.getValue()))
                                || !List.of("APPLIED","ROLLED_BACK","UNCERTAIN").contains(result[0]))
                            throw new IOException("Malformed outcome " + id);
                        if (result[0].equals("ROLLED_BACK")) {
                            line=in.readLine();
                            continue;
                        }
                    }
                    String[] details=operation.split(" ",3);
                    if (details.length<2 || !List.of("deposit","withdraw","craft-grid","sort","craft-output").contains(details[0])
                            || !touched.add("player "+details[1]) || !identified)
                        throw new IOException("Unknown inventory scope " + id);
                    combined.addAll(touched);
                    if (line!=null) line=in.readLine();
                }
            }
        }
        return combined;
    }

    private static boolean hasNewline(Path file) throws IOException {
        try (var ch=FileChannel.open(file,StandardOpenOption.READ)) {
            if (ch.size()==0) return false;
            var last=ByteBuffer.allocate(1);
            return ch.read(last,ch.size()-1)==1 && last.get(0)==10;
        }
    }

    private static String decode(String word) {
        return new String(Base64.getDecoder().decode(word),StandardCharsets.UTF_8);
    }

    private static void update(CRC32C crc,String line) {
        crc.update((line+"\n").getBytes(StandardCharsets.UTF_8));
    }

    static WarehouseFootprint load(Path file) throws IOException {
        var footprint=new WarehouseFootprint();
        if (Files.notExists(file)) return footprint;
        if (!Files.isRegularFile(file,LinkOption.NOFOLLOW_LINKS) || Files.size(file)>FOOTPRINT_BYTES || !hasNewline(file))
            throw new IOException("Unreadable warehouse isolation file");
        var lines=Files.readAllLines(file);
        if (lines.size()<3 || !lines.getFirst().equals("XG Storage isolation v1")) throw new IOException("Invalid isolation header");
        var crc=new CRC32C();
        for (String line:lines.subList(1,lines.size()-1)) {
            footprint.readKey(line);
            update(crc,line);
        }
        if (!lines.getLast().equals(Long.toString(crc.getValue()))) throw new IOException("Invalid isolation checksum");
        return footprint;
    }

    static void persist(Path file,WarehouseFootprint footprint) throws IOException {
        var content=new StringBuilder("XG Storage isolation v1\n");
        var crc=new CRC32C();
        for (String key:footprint.keys().stream().sorted().toList()) {
            update(crc,key);
            content.append(key).append('\n');
        }
        var data=ByteBuffer.wrap(content.append(crc.getValue()).append('\n').toString().getBytes(StandardCharsets.UTF_8));
        if (data.remaining()>FOOTPRINT_BYTES) throw new IOException("Warehouse isolation exceeds safety limit");
        Path temporary=Files.createTempFile(file.getParent(),"warehouse-isolation-", ".tmp");
        try {
            try (var ch=FileChannel.open(temporary,StandardOpenOption.WRITE)) {
                while(data.hasRemaining()) ch.write(data);
                ch.force(true);
            }
            Files.move(temporary,file,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING);
            // 确认目录项持久后才归档原日志。无法证明时保留旧日志与全局锁。
            try (var dir=FileChannel.open(file.getParent(),StandardOpenOption.READ)) { dir.force(true); }
        } finally { Files.deleteIfExists(temporary); }
    }
}
