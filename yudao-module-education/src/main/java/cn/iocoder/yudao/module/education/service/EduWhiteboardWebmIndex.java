package cn.iocoder.yudao.module.education.service;

import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.file.Path;

/** Indexes the continuous WebM stream. Upload boundaries may fall inside any EBML element. */
final class EduWhiteboardWebmIndex {

    private static final long EBML = 0x1A45DFA3L;
    private static final long SEGMENT = 0x18538067L;
    private static final long TRACKS = 0x1654AE6BL;
    private static final long TRACK_ENTRY = 0xAE;
    private static final long TRACK_NUMBER = 0xD7;
    private static final long TRACK_TYPE = 0x83;
    private static final long CLUSTER = 0x1F43B675L;
    private static final long TIMECODE = 0xE7;
    private static final long SIMPLE_BLOCK = 0xA3;
    private static final long BLOCK_GROUP = 0xA0;
    private static final long BLOCK = 0xA1;
    private static final long REFERENCE_BLOCK = 0xFB;
    private static final long MAX_INIT_BYTES = 1024 * 1024;

    private EduWhiteboardWebmIndex() {
    }

    record State(long next, long clusterStart, long clusterEnd, boolean clusterHasTimecode,
                 boolean clusterHasVideo, long videoTrack, long initLength, long seekOffset) {
        static State initial() {
            return new State(0, -1, -1, false, false, 0, 0, -1);
        }
    }

    static boolean startsWithHeader(byte[] bytes) {
        return bytes.length >= 4 && (bytes[0] & 0xff) == 0x1a && (bytes[1] & 0xff) == 0x45
                && (bytes[2] & 0xff) == 0xdf && (bytes[3] & 0xff) == 0xa3;
    }

    static State advance(Path input, State before, long available) throws IOException {
        if (before.next() < 0) {
            return before;
        }
        long next = before.next();
        long clusterStart = before.clusterStart();
        long clusterEnd = before.clusterEnd();
        boolean clusterHasTimecode = before.clusterHasTimecode();
        boolean clusterHasVideo = before.clusterHasVideo();
        long videoTrack = before.videoTrack();
        long initLength = before.initLength();
        long seekOffset = before.seekOffset();
        try (RandomAccessFile file = new RandomAccessFile(input.toFile(), "r")) {
            Reader reader = new Reader(file, available);
            while (next < available) {
                if (initLength == 0 && next > MAX_INIT_BYTES) {
                    return new State(-1, -1, -1, false, false, videoTrack, 0, -1);
                }
                Element element = reader.element(next, available);
                if (element == null) {
                    break;
                }
                if (element.id() == CLUSTER) {
                    if (clusterEnd != Long.MAX_VALUE && next < clusterEnd) {
                        throw new InvalidEbml();
                    }
                    if (initLength == 0 && videoTrack > 0) {
                        initLength = next;
                    }
                    clusterStart = next;
                    clusterEnd = element.end();
                    clusterHasTimecode = false;
                    clusterHasVideo = false;
                    next = element.data();
                    continue;
                }
                if (element.id() == SEGMENT && clusterStart < 0) {
                    next = element.data();
                    continue;
                }
                if (element.end() == Long.MAX_VALUE) {
                    throw new InvalidEbml();
                }
                if (element.end() > available) {
                    break;
                }
                if (clusterStart < 0 || next >= clusterEnd) {
                    if (element.id() == TRACKS && element.end() <= MAX_INIT_BYTES) {
                        videoTrack = findVideoTrack(reader, element);
                    }
                } else {
                    if (element.end() > clusterEnd) {
                        throw new InvalidEbml();
                    }
                    if (element.id() == TIMECODE) {
                        clusterHasTimecode = true;
                    }
                    if (!clusterHasVideo && videoTrack > 0) {
                        VideoBlock block = firstVideoBlock(reader, element, videoTrack);
                        if (block != VideoBlock.NONE) {
                            clusterHasVideo = true;
                            if (block == VideoBlock.KEYFRAME && initLength > 0 && clusterHasTimecode) {
                                seekOffset = clusterStart;
                            }
                        }
                    }
                }
                if (element.id() == EBML && next != 0) {
                    throw new InvalidEbml();
                }
                next = element.end();
            }
        } catch (InvalidEbml ignored) {
            // The archive remains intact and can still be validated by FFmpeg. Fall back to upload 0
            // if the stream offers no known-safe Cluster boundary.
            next = -1;
        }
        return new State(next, clusterStart, clusterEnd, clusterHasTimecode, clusterHasVideo,
                videoTrack, initLength, seekOffset);
    }

    private enum VideoBlock { NONE, DELTA, KEYFRAME }

    private static VideoBlock firstVideoBlock(Reader reader, Element element, long videoTrack)
            throws IOException, InvalidEbml {
        if (element.id() == SIMPLE_BLOCK) {
            Vint track = reader.vint(element.data(), element.end(), true, 8);
            if (track != null && track.value() == videoTrack) {
                long flags = element.data() + track.width() + 2;
                return flags < element.end() && (reader.byteAt(flags) & 0x80) != 0
                        ? VideoBlock.KEYFRAME : VideoBlock.DELTA;
            }
        }
        if (element.id() == BLOCK_GROUP) {
            boolean video = false;
            boolean reference = false;
            for (long position = element.data(); position < element.end(); ) {
                Element child = reader.completeElement(position, element.end());
                if (child.id() == BLOCK) {
                    Vint track = reader.vint(child.data(), child.end(), true, 8);
                    video = track != null && track.value() == videoTrack && child.data() + track.width() + 2 < child.end();
                } else if (child.id() == REFERENCE_BLOCK) {
                    reference = true;
                }
                position = child.end();
            }
            if (video) {
                return reference ? VideoBlock.DELTA : VideoBlock.KEYFRAME;
            }
        }
        return VideoBlock.NONE;
    }

    private static long findVideoTrack(Reader reader, Element tracks) throws IOException, InvalidEbml {
        for (long position = tracks.data(); position < tracks.end(); ) {
            Element entry = reader.completeElement(position, tracks.end());
            if (entry.id() == TRACK_ENTRY) {
                long number = 0;
                long type = 0;
                for (long fieldPosition = entry.data(); fieldPosition < entry.end(); ) {
                    Element field = reader.completeElement(fieldPosition, entry.end());
                    if (field.id() == TRACK_NUMBER) {
                        number = reader.unsigned(field);
                    }
                    if (field.id() == TRACK_TYPE) {
                        type = reader.unsigned(field);
                    }
                    fieldPosition = field.end();
                }
                if (type == 1 && number > 0) {
                    return number;
                }
            }
            position = entry.end();
        }
        return 0;
    }

    private record Element(long id, long data, long end) {
    }

    private record Vint(long value, int width) {
    }

    private static final class InvalidEbml extends Exception {
    }

    private static final class Reader {
        private final RandomAccessFile file;
        private final long available;
        private final byte[] buffer = new byte[8192];
        private long bufferStart = -1;
        private int bufferLength;

        private Reader(RandomAccessFile file, long available) {
            this.file = file;
            this.available = available;
        }

        int byteAt(long position) throws IOException {
            if (position < bufferStart || position >= bufferStart + bufferLength) {
                file.seek(position);
                bufferStart = position;
                bufferLength = (int) Math.min(buffer.length, available - position);
                file.readFully(buffer, 0, bufferLength);
            }
            return buffer[(int) (position - bufferStart)] & 0xff;
        }

        Vint vint(long position, long limit, boolean stripMarker, int maxWidth) throws IOException, InvalidEbml {
            if (position >= limit) {
                return null;
            }
            int first = byteAt(position);
            if (first == 0) {
                throw new InvalidEbml();
            }
            int width = Integer.numberOfLeadingZeros(first) - 23;
            if (width > maxWidth) {
                throw new InvalidEbml();
            }
            if (position + width > limit) {
                return null;
            }
            long value = stripMarker ? first & ((1 << (8 - width)) - 1) : first;
            for (int offset = 1; offset < width; offset++) {
                value = (value << 8) | byteAt(position + offset);
            }
            return new Vint(value, width);
        }

        Element element(long position, long limit) throws IOException, InvalidEbml {
            Vint id = vint(position, limit, false, 4);
            if (id == null) {
                return null;
            }
            Vint size = vint(position + id.width(), limit, true, 8);
            if (size == null) {
                return null;
            }
            long data = position + id.width() + size.width();
            long unknownSize = (1L << (7 * size.width())) - 1;
            return new Element(id.value(), data, size.value() == unknownSize ? Long.MAX_VALUE : data + size.value());
        }

        Element completeElement(long position, long limit) throws IOException, InvalidEbml {
            Element element = element(position, limit);
            if (element == null || element.end() > limit) {
                throw new InvalidEbml();
            }
            return element;
        }

        long unsigned(Element element) throws IOException, InvalidEbml {
            if (element.end() - element.data() > 8) {
                throw new InvalidEbml();
            }
            long value = 0;
            for (long position = element.data(); position < element.end(); position++) {
                value = (value << 8) | byteAt(position);
            }
            return value;
        }
    }
}
