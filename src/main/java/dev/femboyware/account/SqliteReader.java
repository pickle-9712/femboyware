package dev.femboyware.account;

import java.io.EOFException;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Just enough SQLite to read every row of one ordinary table, without bundling a native library. It
 * only ever opens the files for reading, and includes changes still sitting in the write-ahead log,
 * so it works while the program that owns the database is running.
 */
final class SqliteReader implements AutoCloseable {
	private static final int TRIES = 5;

	private final FileChannel db;
	/** The newest committed copy of each page that's still in the write-ahead log. */
	private final Map<Integer, byte[]> walPages;
	private final int pageSize, usable;
	private final Charset charset;

	private SqliteReader(Path file, byte[] wal) throws IOException {
		db = FileChannel.open(file, StandardOpenOption.READ);
		try {
			byte[] head = readAt(0, 100);
			if (!new String(head, 0, 15, StandardCharsets.US_ASCII).equals("SQLite format 3")) throw new IOException("Not an SQLite database");
			int size = u16(head, 16);
			pageSize = size == 1 ? 65536 : size;
			if (pageSize < 512) throw new IOException("Bad page size");
			usable = pageSize - (head[20] & 0xFF);
			charset = switch (i32(head, 56)) {
				case 2 -> StandardCharsets.UTF_16LE;
				case 3 -> StandardCharsets.UTF_16BE;
				default -> StandardCharsets.UTF_8;
			};
			walPages = readWal(wal, pageSize);
		} catch (IOException | RuntimeException e) {
			db.close();
			throw e;
		}
	}

	/** Every row of a table, as column name to value (Long, Double, String, byte[] or null). */
	static List<Map<String, Object>> rows(Path file, String table) throws IOException {
		Path walFile = file.resolveSibling(file.getFileName() + "-wal");
		IOException last = null;
		for (int i = 0; i < TRIES; i++) {
			byte[] wal = Files.exists(walFile) ? Files.readAllBytes(walFile) : new byte[0];
			try (SqliteReader reader = new SqliteReader(file, wal)) {
				List<Map<String, Object>> rows = reader.table(table);
				// If the log moved on while we read, the pages may not belong together: go again
				byte[] now = Files.exists(walFile) ? Files.readAllBytes(walFile) : new byte[0];
				if (Arrays.equals(wal, now)) return rows;
				last = new IOException("The database was busy");
			} catch (RuntimeException e) {
				last = new IOException("The database couldn't be read", e);
			}
		}
		throw last;
	}

	@Override
	public void close() throws IOException {
		db.close();
	}

	// ---------------------------------------------------------------- tables

	private List<Map<String, Object>> table(String name) throws IOException {
		List<Object[]> schema = new ArrayList<>();
		walk(1, schema, 0);
		for (Object[] entry : schema) {
			// type, name, tbl_name, rootpage, sql
			if (!"table".equals(entry[0]) || !name.equals(entry[1])) continue;
			List<String> columns = columns((String) entry[4]);
			List<Object[]> records = new ArrayList<>();
			walk(((Long) entry[3]).intValue(), records, 0);
			List<Map<String, Object>> rows = new ArrayList<>();
			for (Object[] record : records) {
				Map<String, Object> row = new LinkedHashMap<>();
				for (int i = 0; i < columns.size(); i++) row.put(columns.get(i), i < record.length ? record[i] : null);
				rows.add(row);
			}
			return rows;
		}
		throw new IOException("No " + name + " table");
	}

	/** Column names out of the table's CREATE statement: the first word of each top-level part. */
	private static List<String> columns(String sql) {
		List<String> names = new ArrayList<>();
		String body = sql.substring(sql.indexOf('(') + 1, sql.lastIndexOf(')'));
		int depth = 0, start = 0;
		for (int i = 0; i <= body.length(); i++) {
			char c = i < body.length() ? body.charAt(i) : ',';
			if (c == '(') depth++;
			else if (c == ')') depth--;
			else if (c == ',' && depth == 0) {
				String word = body.substring(start, i).trim().split("[\\s(]", 2)[0].replaceAll("[\"`\\[\\]]", "");
				start = i + 1;
				switch (word.toUpperCase(Locale.ROOT)) {
					case "", "PRIMARY", "FOREIGN", "UNIQUE", "CHECK", "CONSTRAINT" -> {
					}
					default -> names.add(word.toLowerCase(Locale.ROOT));
				}
			}
		}
		return names;
	}

	/** Collect the records of a table's b-tree, in order. */
	private void walk(int pageNumber, List<Object[]> out, int depth) throws IOException {
		if (depth > 20) throw new IOException("The database is damaged");
		byte[] page = page(pageNumber);
		int head = pageNumber == 1 ? 100 : 0;
		int type = page[head], cells = u16(page, head + 3);
		if (type == 5) {
			for (int i = 0; i < cells; i++) walk(i32(page, u16(page, head + 12 + i * 2)), out, depth + 1);
			walk(i32(page, head + 8), out, depth + 1);
		} else if (type == 13) {
			for (int i = 0; i < cells; i++) out.add(record(payload(page, u16(page, head + 8 + i * 2))));
		} else {
			throw new IOException("Not a table page");
		}
	}

	/** One cell's whole payload, following its overflow pages when it's too long for this one. */
	private byte[] payload(byte[] page, int cell) throws IOException {
		int[] at = {cell};
		long length = varint(page, at);
		varint(page, at); // row id
		if (length < 0 || length > 64 << 20) throw new IOException("The database is damaged");
		int total = (int) length, max = usable - 35, local = total;
		if (total > max) {
			int min = (usable - 12) * 32 / 255 - 23;
			local = min + (total - min) % (usable - 4);
			if (local > max) local = min;
		}
		byte[] out = new byte[total];
		System.arraycopy(page, at[0], out, 0, local);
		int next = local < total ? i32(page, at[0] + local) : 0;
		for (int done = local; done < total; ) {
			byte[] more = page(next);
			int n = Math.min(total - done, usable - 4);
			System.arraycopy(more, 4, out, done, n);
			done += n;
			next = i32(more, 0);
		}
		return out;
	}

	private Object[] record(byte[] data) {
		int[] at = {0};
		int headerEnd = (int) varint(data, at);
		List<Object> values = new ArrayList<>();
		int body = headerEnd;
		while (at[0] < headerEnd) {
			long type = varint(data, at);
			if (type >= 12) {
				int n = (int) ((type - 12) / 2);
				values.add(type % 2 == 0 ? Arrays.copyOfRange(data, body, body + n) : new String(data, body, n, charset));
				body += n;
				continue;
			}
			int n = switch ((int) type) {
				case 1, 2, 3, 4 -> (int) type;
				case 5 -> 6;
				case 6, 7 -> 8;
				default -> 0;
			};
			long v = n == 0 ? 0 : data[body];
			for (int i = 1; i < n; i++) v = v << 8 | data[body + i] & 0xFF;
			body += n;
			values.add(type == 0 ? null : type == 7 ? (Object) Double.longBitsToDouble(v) : (Object) (type == 9 ? 1L : v));
		}
		return values.toArray();
	}

	// ---------------------------------------------------------------- pages

	private byte[] page(int number) throws IOException {
		if (number < 1) throw new IOException("The database is damaged");
		byte[] fromLog = walPages.get(number);
		return fromLog != null ? fromLog : readAt((number - 1L) * pageSize, pageSize);
	}

	private byte[] readAt(long position, int length) throws IOException {
		ByteBuffer buffer = ByteBuffer.allocate(length);
		while (buffer.hasRemaining()) {
			if (db.read(buffer, position + buffer.position()) < 0) throw new EOFException("The database is cut short");
		}
		return buffer.array();
	}

	/**
	 * The pages in the write-ahead log. Frames count up to the last commit whose running checksum still
	 * adds up; anything after that is half-written or left over from before the log last started again.
	 */
	private static Map<Integer, byte[]> readWal(byte[] wal, int pageSize) {
		Map<Integer, byte[]> pages = new HashMap<>();
		if (wal.length < 32 || (i32(wal, 0) & ~1) != 0x377F0682 || i32(wal, 8) != pageSize) return pages;
		boolean bigEndian = (wal[3] & 1) == 1;
		int[] sum = {0, 0};
		checksum(wal, 0, 24, bigEndian, sum);
		if (sum[0] != i32(wal, 24) || sum[1] != i32(wal, 28)) return pages;
		Map<Integer, byte[]> pending = new HashMap<>();
		for (int at = 32; at + 24 + pageSize <= wal.length; at += 24 + pageSize) {
			if (i32(wal, at + 8) != i32(wal, 16) || i32(wal, at + 12) != i32(wal, 20)) break;
			checksum(wal, at, 8, bigEndian, sum);
			checksum(wal, at + 24, pageSize, bigEndian, sum);
			if (sum[0] != i32(wal, at + 16) || sum[1] != i32(wal, at + 20)) break;
			pending.put(i32(wal, at), Arrays.copyOfRange(wal, at + 24, at + 24 + pageSize));
			if (i32(wal, at + 4) != 0) {
				pages.putAll(pending);
				pending.clear();
			}
		}
		return pages;
	}

	private static void checksum(byte[] b, int from, int length, boolean bigEndian, int[] sum) {
		for (int i = from; i < from + length; i += 8) {
			int x = i32(b, i), y = i32(b, i + 4);
			sum[0] += (bigEndian ? x : Integer.reverseBytes(x)) + sum[1];
			sum[1] += (bigEndian ? y : Integer.reverseBytes(y)) + sum[0];
		}
	}

	private static int u16(byte[] b, int i) {
		return (b[i] & 0xFF) << 8 | b[i + 1] & 0xFF;
	}

	private static int i32(byte[] b, int i) {
		return u16(b, i) << 16 | u16(b, i + 2);
	}

	/** SQLite's variable-length number, moving {@code at} past it. */
	private static long varint(byte[] b, int[] at) {
		long v = 0;
		for (int i = 0; i < 8; i++) {
			byte c = b[at[0]++];
			v = v << 7 | c & 0x7F;
			if (c >= 0) return v;
		}
		return v << 8 | b[at[0]++] & 0xFF;
	}
}
