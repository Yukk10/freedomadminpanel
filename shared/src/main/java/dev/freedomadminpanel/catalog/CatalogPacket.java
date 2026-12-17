package dev.freedomadminpanel.catalog;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;

/** Paper → Velocity → Fabric. Each part fits in a Bukkit plugin message. */
public final class CatalogPacket {
    public static final String CHANNEL = "freedomadminpanel:catalog";
    public static final byte REQUEST = 4;
    public static final byte RESPONSE = 5;
    public static final int MAX_PARTS = 256;
    // Старший бит поля total отмечает неполный снимок, остальные биты — число частей.
    public static final int PARTIAL = 0x8000;

    public static final class CatalogFullException extends IOException {
        public CatalogFullException() {
            super("Превышен лимит в " + MAX_PARTS + " частей справочника ItemsAdder");
        }
    }

    private static final int MAX_BYTES = 30000;

    public record Row(String id, String nameJson, String material, String model,
                      List<Float> floats, List<Boolean> flags, List<String> strings, List<Integer> colors) {}

    private CatalogPacket() {}

    public static byte[] response(int request, int index, int total, byte[] body) {
        return ByteBuffer.allocate(9 + body.length).put(RESPONSE).putInt(request)
            .putShort((short) index).putShort((short) total).put(body).array();
    }

    public static final class Builder {
        private final List<byte[]> parts = new ArrayList<>();
        private final ByteArrayOutputStream current = new ByteArrayOutputStream();

        public void add(Row row) throws IOException {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            DataOutputStream out = new DataOutputStream(bytes);
            out.writeUTF(row.id());
            out.writeUTF(row.nameJson());
            out.writeUTF(row.material());
            out.writeUTF(row.model());
            out.writeShort(row.floats().size());
            for (float value : row.floats()) out.writeFloat(value);
            out.writeShort(row.flags().size());
            for (boolean value : row.flags()) out.writeBoolean(value);
            out.writeShort(row.strings().size());
            for (String value : row.strings()) out.writeUTF(value);
            out.writeShort(row.colors().size());
            for (int value : row.colors()) out.writeInt(value);
            if (bytes.size() > MAX_BYTES) throw new IOException("Слишком большая модель " + row.id());
            if (current.size() + bytes.size() > MAX_BYTES) {
                if (parts.size() >= MAX_PARTS - 1) throw new CatalogFullException();
                parts.add(current.toByteArray());
                current.reset();
            }
            bytes.writeTo(current);
        }

        public List<byte[]> finish() {
            parts.add(current.toByteArray());
            return List.copyOf(parts);
        }
    }

    public static List<Row> readRows(DataInputStream in) throws IOException {
        if (in.available() > MAX_BYTES) throw new IOException("Слишком большой пакет");
        List<Row> rows = new ArrayList<>();
        while (in.available() > 0) {
            String id = in.readUTF();
            String nameJson = in.readUTF();
            String material = in.readUTF();
            String model = in.readUTF();
            List<Float> floats = new ArrayList<>();
            for (int i = in.readUnsignedShort(); i > 0; i--) floats.add(in.readFloat());
            List<Boolean> flags = new ArrayList<>();
            for (int i = in.readUnsignedShort(); i > 0; i--) flags.add(in.readBoolean());
            List<String> strings = new ArrayList<>();
            for (int i = in.readUnsignedShort(); i > 0; i--) strings.add(in.readUTF());
            List<Integer> colors = new ArrayList<>();
            for (int i = in.readUnsignedShort(); i > 0; i--) colors.add(in.readInt());
            rows.add(new Row(id, nameJson, material, model, floats, flags, strings, colors));
        }
        return rows;
    }
}
