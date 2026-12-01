package bd.uoms.app.sync.peer

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertThrows
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.ByteBuffer

class PeerSyncFrameCodecTest {
    @Test
    fun roundTripsPayload() {
        val payload = """{"eventId":"e-1","schemaVersion":1}""".toByteArray()
        val output = ByteArrayOutputStream()

        PeerSyncFrameCodec.writeFrame(output, payload)

        assertArrayEquals(payload, PeerSyncFrameCodec.readFrame(ByteArrayInputStream(output.toByteArray())))
    }

    @Test
    fun rejectsEmptyPayload() {
        assertThrows(IllegalArgumentException::class.java) {
            PeerSyncFrameCodec.writeFrame(ByteArrayOutputStream(), byteArrayOf())
        }
    }

    @Test
    fun rejectsOversizedLengthBeforeAllocatingPayload() {
        val header = ByteBuffer.allocate(4).putInt(PeerSyncFrameCodec.MAX_FRAME_BYTES + 1).array()
        assertThrows(IOException::class.java) {
            PeerSyncFrameCodec.readFrame(ByteArrayInputStream(header))
        }
    }

    @Test
    fun rejectsTruncatedPayload() {
        val output = ByteArrayOutputStream()
        output.write(ByteBuffer.allocate(4).putInt(5).array())
        output.write(byteArrayOf(1, 2))
        assertThrows(IOException::class.java) {
            PeerSyncFrameCodec.readFrame(ByteArrayInputStream(output.toByteArray()))
        }
    }

    @Test
    fun rejectsTamperedPayload() {
        val output = ByteArrayOutputStream()
        PeerSyncFrameCodec.writeFrame(output, byteArrayOf(1, 2, 3))
        val encoded = output.toByteArray()
        encoded[4] = 9

        assertThrows(IOException::class.java) {
            PeerSyncFrameCodec.readFrame(ByteArrayInputStream(encoded))
        }
    }
}
