package org.ohia.facade.receive;

import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;

/**
 * What a collected attachment really is, decided from its BYTES. A referral's attachments are not all images: a
 * partner sends photos and radiographs, and also documents such as a PDF report or a plain-text note. The declared
 * content type comes from a stranger's payload and is only ever used as a hint for text, which has no signature of
 * its own; what the page may show is always decided by the bytes.
 */
public final class Attachments {

    public static final String IMAGE = "image";
    public static final String PDF = "pdf";
    public static final String TEXT = "text";
    /** Stored and offered as a download; never opened by the page. */
    public static final String OTHER = "other";

    private static final int MAX_TEXT_BYTES = 200_000;

    private Attachments() {
    }

    /** The media type the bytes really are: image/jpeg, image/png, application/pdf, text/plain, or null when none of these. */
    public static String sniff(byte[] b, String declared) {
        String image = ImageSniffer.sniff(b);
        if (image != null) {
            return image;
        }
        if (b != null && b.length >= 5 && b[0] == '%' && b[1] == 'P' && b[2] == 'D' && b[3] == 'F' && b[4] == '-') {
            return "application/pdf";
        }
        if (b != null && declared != null && declared.split(";")[0].trim().equalsIgnoreCase("text/plain") && b.length <= MAX_TEXT_BYTES && isText(b)) {
            return "text/plain";
        }
        return null;
    }

    public static String kind(String sniffedType) {
        if (sniffedType == null) {
            return OTHER;
        }
        return sniffedType.startsWith("image/") ? IMAGE : sniffedType.equals("application/pdf") ? PDF : sniffedType.equals("text/plain") ? TEXT : OTHER;
    }

    /** Valid UTF-8 with no control characters other than tab, line feed and carriage return. */
    private static boolean isText(byte[] b) {
        try {
            String s = StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(b)).toString();
            return s.chars().noneMatch(c -> c < 0x20 && c != '\t' && c != '\n' && c != '\r');
        } catch (CharacterCodingException e) {
            return false;
        }
    }
}
