package org.ganimede.suggestions.core;

import java.nio.charset.StandardCharsets;

/** A multipart/form-data body of one part (RFC 7578), written by hand: no library. */
public final class Multipart {
    private Multipart() {}

    /** The Content-Type header of a body separated by {@code boundary}. */
    public static String type(String boundary) {
        return "multipart/form-data; boundary=" + boundary;
    }

    /** One file part {@code field}, always named photo.jpg, of type image/jpeg. */
    public static byte[] file(String boundary, String field, byte[] jpeg) {
        return part(boundary, "Content-Disposition: form-data; name=\"" + field + "\"; filename=\"photo.jpg\"\r\n"
                + "Content-Type: image/jpeg\r\n", jpeg);
    }

    /** One text part {@code field}. */
    public static byte[] text(String boundary, String field, String value) {
        return part(boundary, "Content-Disposition: form-data; name=\"" + field + "\"\r\n", value.getBytes(StandardCharsets.UTF_8));
    }

    private static byte[] part(String boundary, String headers, byte[] value) {
        byte[] head = ("--" + boundary + "\r\n" + headers + "\r\n").getBytes(StandardCharsets.UTF_8);
        byte[] tail = ("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.UTF_8);
        byte[] body = new byte[head.length + value.length + tail.length];
        System.arraycopy(head, 0, body, 0, head.length);
        System.arraycopy(value, 0, body, head.length, value.length);
        System.arraycopy(tail, 0, body, head.length + value.length, tail.length);
        return body;
    }
}
