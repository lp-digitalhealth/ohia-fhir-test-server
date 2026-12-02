package org.ohia.facade.receive;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

/** An attachment is whatever its bytes are: an image, a PDF, plain text, or something the page will not open. */
class AttachmentsTest {

    static final byte[] PDF = "%PDF-1.4\n1 0 obj\n<<>>\nendobj\n%%EOF".getBytes(StandardCharsets.ISO_8859_1);
    static final byte[] JPEG = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 0, 0x10};

    @Test
    void aPdfIsRecognisedFromItsBytesWhateverWasDeclared() {
        assertEquals("application/pdf", Attachments.sniff(PDF, "application/pdf"));
        assertEquals("application/pdf", Attachments.sniff(PDF, "image/jpeg"));
        assertEquals("application/pdf", Attachments.sniff(PDF, null));
        assertEquals(Attachments.PDF, Attachments.kind("application/pdf"));
    }

    @Test
    void anImageDeclaredAsAPdfIsStillAnImage() {
        assertEquals("image/jpeg", Attachments.sniff(JPEG, "application/pdf"));
        assertEquals(Attachments.IMAGE, Attachments.kind("image/jpeg"));
    }

    @Test
    void plainTextIsRecognisedOnlyWhenDeclaredAndReallyText() {
        byte[] note = "Clinical note.\nTooth #4, caf\u00e9.".getBytes(StandardCharsets.UTF_8);
        assertEquals("text/plain", Attachments.sniff(note, "text/plain; charset=utf-8"));
        assertNull(Attachments.sniff(note, "application/octet-stream"));
        assertNull(Attachments.sniff(new byte[] {'a', 0, 'b'}, "text/plain"));
        assertNull(Attachments.sniff(new byte[] {(byte) 0xC3, (byte) 0x28}, "text/plain"));
    }

    @Test
    void anythingElseIsOtherAndPdfBytesClaimedAsHtmlAreNeverHtml() {
        assertNull(Attachments.sniff("<html><script>alert(1)</script></html>".getBytes(StandardCharsets.UTF_8), "text/html"));
        assertEquals(Attachments.OTHER, Attachments.kind(null));
        assertNull(Attachments.sniff(null, "application/pdf"));
    }
}
