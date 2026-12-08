package cn.iocoder.yudao.module.education.service;

import cn.iocoder.yudao.module.education.dal.dataobject.EduWhiteboardVideoDO;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.attribute.PosixFilePermissions;

@Component
class EduWhiteboardVideoStorage {

    private final Path root;

    EduWhiteboardVideoStorage(@Value("${edu.whiteboard.video.storage-dir:}") String storageDir) {
        this.root = storageDir.isBlank() ? null : Path.of(storageDir).toAbsolutePath().normalize();
    }

    boolean isConfigured() {
        return root != null;
    }

    void ensureWritable() throws IOException {
        createDirectories(root);
        if (!Files.isWritable(root)) {
            throw new IOException("Video storage directory is not writable");
        }
    }

    Path directory(EduWhiteboardVideoDO recording) {
        return root.resolve(recording.getTenantId().toString()).resolve(recording.getId().toString());
    }

    Path source(EduWhiteboardVideoDO recording) {
        return directory(recording).resolve("source.webm");
    }

    Path rendition(EduWhiteboardVideoDO recording, int quality) {
        return directory(recording).resolve(quality + ".mp4");
    }

    void append(EduWhiteboardVideoDO recording, byte[] bytes) throws IOException {
        Path source = source(recording);
        createDirectories(source.getParent());
        long committed = recording.getByteCount();
        try (FileChannel channel = FileChannel.open(source, StandardOpenOption.CREATE, StandardOpenOption.WRITE)) {
            if (channel.size() < committed) {
                throw new IOException("Video source is shorter than its committed byte count");
            }
            // The database transaction may have rolled back after its bytes were written.
            channel.truncate(committed);
            channel.position(committed);
            ByteBuffer buffer = ByteBuffer.wrap(bytes);
            while (buffer.hasRemaining()) {
                channel.write(buffer);
            }
            channel.force(true);
        }
    }

    void truncateToCommittedSize(EduWhiteboardVideoDO recording) throws IOException {
        try (FileChannel channel = FileChannel.open(source(recording), StandardOpenOption.WRITE)) {
            if (channel.size() < recording.getByteCount()) {
                throw new IOException("Video source is shorter than its committed byte count");
            }
            channel.truncate(recording.getByteCount());
        }
    }

    byte[] read(EduWhiteboardVideoDO recording, long offset, int length) throws IOException {
        ByteBuffer buffer = ByteBuffer.allocate(length);
        try (FileChannel channel = FileChannel.open(source(recording), StandardOpenOption.READ)) {
            channel.position(offset);
            while (buffer.hasRemaining()) {
                if (channel.read(buffer) < 0) {
                    throw new IOException("Video source ended before the committed byte range");
                }
            }
        }
        return buffer.array();
    }

    private static void createDirectories(Path path) throws IOException {
        if (path.getFileSystem().supportedFileAttributeViews().contains("posix")) {
            Files.createDirectories(path, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rwx------")));
        } else {
            Files.createDirectories(path);
        }
    }
}
