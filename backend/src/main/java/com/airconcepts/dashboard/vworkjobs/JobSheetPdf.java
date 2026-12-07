package com.airconcepts.dashboard.vworkjobs;

import com.airconcepts.dashboard.time.BusinessTime;
import com.airconcepts.dashboard.vwork.VworkJobSheet;
import java.awt.Color;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.awt.geom.AffineTransform;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts.FontName;
import org.apache.pdfbox.pdmodel.graphics.image.JPEGFactory;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.springframework.stereotype.Component;

@Component
public class JobSheetPdf {
  public static final int MAX_BYTES = 10_000_000;
  private static final DateTimeFormatter NZ = DateTimeFormatter.ofPattern("EEEE, d MMMM uuuu, h:mma", Locale.forLanguageTag("en-NZ"))
      .withZone(BusinessTime.ZONE);
  private static final DateTimeFormatter FOOTER = DateTimeFormatter.ofPattern("dd MMM uuuu 'at' HH:mm 'UTC'xx", Locale.ENGLISH)
      .withZone(BusinessTime.ZONE);

  static final class TooLarge extends IOException {}

  public byte[] render(VworkJobSheet report, Instant generatedAt) throws IOException {
    try {
      return render(report, generatedAt, 1440, .83f);
    } catch (TooLarge firstPass) {
      return render(report, generatedAt, 1000, .68f);
    }
  }

  private byte[] render(VworkJobSheet report, Instant generatedAt, int pixels, float quality) throws IOException {
    try (var doc = new PDDocument()) {
      try (var pages = new Pages(doc, pixels, quality)) {
        pages.render(report, generatedAt);
      }
      var buffer = new ByteArrayOutputStream();
      doc.save(new OutputStream() {
        @Override public void write(int value) throws IOException {
          if (buffer.size() == MAX_BYTES) throw new TooLarge();
          buffer.write(value);
        }
        @Override public void write(byte[] bytes, int offset, int length) throws IOException {
          if (length > MAX_BYTES - buffer.size()) throw new TooLarge();
          buffer.write(bytes, offset, length);
        }
      });
      return buffer.toByteArray();
    }
  }

  private static String localTime(String value) {
    if (!value.matches("\\d{4}-\\d{2}-\\d{2}T\\S+")) return value;
    try {
      return NZ.format(OffsetDateTime.parse(value.matches(".*[+-]\\d{2}$") ? value + ":00" : value).toInstant());
    } catch (DateTimeParseException invalid) {
      try { return NZ.format(LocalDateTime.parse(value).toInstant(ZoneOffset.UTC)); }
      catch (DateTimeParseException localInvalid) { return value; }
    }
  }

  private static BufferedImage resize(byte[] content, int limit) throws IOException {
    try (var input = new MemoryCacheImageInputStream(new ByteArrayInputStream(content))) {
      var readers = ImageIO.getImageReaders(input);
      if (!readers.hasNext()) throw new IOException("Invalid job sheet image");
      var reader = readers.next();
      try {
        reader.setInput(input, true, true);
        int width = reader.getWidth(0), height = reader.getHeight(0);
        if (width < 1 || height < 1 || (long) width * height > 100_000_000)
          throw new IOException("Job sheet image dimensions exceed the limit");
        double scale = Math.min(1d, (double) limit / Math.max(width, height));
        int sample = Math.max(1, Math.max(width, height) / limit);
        var parameters = reader.getDefaultReadParam();
        parameters.setSourceSubsampling(sample, sample, 0, 0);
        var source = reader.read(0, parameters);
        int orientation = jpegOrientation(content);
        boolean swapAxes = orientation >= 5;
        var output = new BufferedImage(Math.max(1, (int) ((swapAxes ? height : width) * scale)),
            Math.max(1, (int) ((swapAxes ? width : height) * scale)), BufferedImage.TYPE_INT_RGB);
        var graphics = output.createGraphics();
        try {
          graphics.setColor(Color.WHITE);
          graphics.fillRect(0, 0, output.getWidth(), output.getHeight());
          graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
          double w = source.getWidth(), h = source.getHeight();
          graphics.scale(output.getWidth() / (swapAxes ? h : w), output.getHeight() / (swapAxes ? w : h));
          var transform = switch (orientation) {
            case 2 -> new AffineTransform(-1, 0, 0, 1, w, 0);
            case 3 -> new AffineTransform(-1, 0, 0, -1, w, h);
            case 4 -> new AffineTransform(1, 0, 0, -1, 0, h);
            case 5 -> new AffineTransform(0, 1, 1, 0, 0, 0);
            case 6 -> new AffineTransform(0, 1, -1, 0, h, 0);
            case 7 -> new AffineTransform(0, -1, -1, 0, h, w);
            case 8 -> new AffineTransform(0, -1, 1, 0, 0, w);
            default -> new AffineTransform();
          };
          graphics.drawImage(source, transform, null);
        } finally { graphics.dispose(); source.flush(); }
        return output;
      } finally { reader.dispose(); }
    }
  }

  /** Reads the JPEG EXIF orientation without trusting metadata offsets or altering the source image. */
  static int jpegOrientation(byte[] bytes) {
    if (bytes.length < 4 || bytes[0] != (byte) 0xff || bytes[1] != (byte) 0xd8) return 1;
    for (int start = 2; start + 4 <= bytes.length && bytes[start] == (byte) 0xff; ) {
      int marker = bytes[start + 1] & 255;
      if (marker == 0xda || marker == 0xd9) break;
      int length = ((bytes[start + 2] & 255) << 8) | (bytes[start + 3] & 255);
      if (length < 2 || length > bytes.length - start - 2) break;
      if (marker == 0xe1 && length >= 16 && bytes[start + 4] == 'E' && bytes[start + 5] == 'x'
          && bytes[start + 6] == 'i' && bytes[start + 7] == 'f' && bytes[start + 8] == 0 && bytes[start + 9] == 0) {
        var tiff = ByteBuffer.wrap(bytes, start + 10, length - 8).slice();
        int order = tiff.getShort(0) & 0xffff;
        if (order != 0x4949 && order != 0x4d4d) return 1;
        tiff.order(order == 0x4949 ? ByteOrder.LITTLE_ENDIAN : ByteOrder.BIG_ENDIAN);
        if (tiff.getShort(2) != 42) return 1;
        int offset = tiff.getInt(4);
        if (offset < 8 || offset > tiff.limit() - 2) return 1;
        int entries = Math.min(tiff.getShort(offset) & 0xffff, (tiff.limit() - offset - 2) / 12);
        for (int i = 0; i < entries; i++) {
          int entry = offset + 2 + i * 12;
          if (tiff.getShort(entry) == 0x0112 && tiff.getShort(entry + 2) == 3 && tiff.getInt(entry + 4) == 1) {
            int orientation = tiff.getShort(entry + 8);
            return orientation >= 1 && orientation <= 8 ? orientation : 1;
          }
        }
      }
      start += length + 2;
    }
    return 1;
  }

  private static final class Pages implements AutoCloseable {
    private static final float TOP = 15, BOTTOM = PDRectangle.A4.getHeight() - 15;
    private static final float LEFT = 14.5f, RIGHT = PDRectangle.A4.getWidth() - LEFT;
    private static final float BODY_LEFT = 23.5f, COLUMN = 273.5f, GAP = 2;
    private static final float ROW = 49, LABEL = 23, LEADING = 14;
    private static final Color INK = new Color(0x333333), BORDER = new Color(0xAAAAAA), LABEL_FILL = new Color(0xEEEEEE);
    private final PDDocument doc;
    private final PDFont regular;
    private final PDFont bold = new PDType1Font(FontName.HELVETICA_BOLD);
    private final int pixels;
    private final float quality;
    private PDPageContentStream content;
    private float y;

    Pages(PDDocument doc, int pixels, float quality) throws IOException {
      this.doc = doc;
      this.pixels = pixels;
      this.quality = quality;
      try (var font = JobSheetPdf.class.getResourceAsStream("/org/apache/pdfbox/resources/ttf/LiberationSans-Regular.ttf")) {
        regular = font == null ? new PDType1Font(FontName.HELVETICA) : PDType0Font.load(doc, font);
      }
    }

    void render(VworkJobSheet report, Instant generatedAt) throws IOException {
      page();
      var values = new LinkedHashMap<String, String>();
      for (var line : report.lines()) values.putIfAbsent(line.label(), line.value());
      String reference = values.getOrDefault("Third party id", report.jobId());
      String customer = values.getOrDefault("Customer name", "");
      String title = String.join(", ", List.of(customer, values.getOrDefault("Template name", "")).stream()
          .filter(value -> !value.isBlank()).toList());
      try (var logo = JobSheetPdf.class.getResourceAsStream("/job-sheet-air-concepts-logo.png")) {
        if (logo == null) throw new IOException("Job sheet logo unavailable");
        content.drawImage(PDImageXObject.createFromByteArray(doc, logo.readAllBytes(), "Air Concepts"),
            29.8f, pdfY(64.4f), 230.5f, 42.3f);
      }
      float headerY = 38;
      for (String line : wrap("Job Sheet: " + reference, bold, 12.3f, 282)) {
        rightText(line, 566, headerY, bold, 12.3f);
        headerY += 14;
      }
      if (values.containsKey("Worker name")) {
        for (String line : wrap("Assigned to: " + values.get("Worker name"), bold, 10, 282)) {
          rightText(line, 566, headerY, bold, 10);
          headerY += LEADING;
        }
      }

      y = Math.max(76, headerY + 6);
      section("Job Information", 145);
      float headingTop = y;
      for (String line : wrap(title, bold, 11.5f, RIGHT - BODY_LEFT - 8)) {
        text(line, BODY_LEFT, y + 14, bold, 11.5f, new Color(0x666666));
        y += 15;
      }
      sides(headingTop, y);
      timing("Actual start time:", values.get("Actual start at"),
          "Planned Start at:", values.get("Planned start at"));
      timing("Actual duration:", values.get("Actual duration"),
          "Planned Duration:", values.get("Planned duration"));
      endSection();

      List<VworkJobSheet.Field> fields = new ArrayList<>(report.details());
      if (fields.isEmpty()) {
        report.lines().stream().filter(line -> "Job details".equals(line.section()))
            .forEach(line -> fields.add(new VworkJobSheet.Field(line.label(), line.value(), null)));
      }
      report.images().stream().filter(image -> !"Proof of delivery".equals(image.section()))
          .filter(image -> fields.stream().noneMatch(field -> field.image() == image)).toList()
          .forEach(image -> fields.add(new VworkJobSheet.Field(image.label(), "", image)));
      if (!fields.isEmpty()) {
        section("Details", ROW + 9);
        for (int i = 0; i < fields.size(); i += 2)
          row(fields.get(i), i + 1 < fields.size() ? fields.get(i + 1) : null);
        endSection();
      }

      steps(report.lines());
      section("Proof of delivery", 34);
      paragraph(customer.isBlank() ? "Signed by:" : "Signed on behalf of " + customer + " by:");
      if (values.containsKey("Signed by")) paragraph(values.get("Signed by"));
      if (values.containsKey("Signed at")) paragraph(localTime(values.get("Signed at")));
      for (var item : report.images()) {
        if ("Proof of delivery".equals(item.section()) && fields.stream().noneMatch(field -> field.image() == item))
          row(new VworkJobSheet.Field(item.label(), "", item), null);
      }
      endSection();

      // Keep useful job information that the vWork print layout has no dedicated slot for.
      section("Additional job information", 32);
      paragraph("vWork job ID: " + report.jobId());
      for (var line : report.lines()) {
        if (supplementary(line)) paragraph(line.label() + ": " + localTime(line.value()));
      }
      endSection();
      ensure(25);
      text("Ran at: " + FOOTER.format(generatedAt), LEFT, y + 17, regular, 10, new Color(0x888888));
    }

    private static boolean supplementary(VworkJobSheet.Line line) {
      String label = line.label();
      String field = fieldName(label);
      if (List.of("Created at", "Updated at", "Created by user id", "Job type", "Worker id", "Customer id",
          "Customer third party id").contains(field)) return false;
      return switch (line.section()) {
        case "Job information" -> !List.of("Third party id", "Template name", "Worker name", "Actual start at",
            "Planned start at", "Actual duration", "Planned duration", "Published at", "Published by", "Created by").contains(label)
            && !label.startsWith("Section / Title");
        case "Customer and asset information" -> !"Customer name".equals(label);
        case "Job details", "Location" -> false;
        case "Job steps" -> label.contains(" / ") && !stepField(field);
        case "Proof of delivery" -> !"Signed by".equals(label) && !"Signed at".equals(label);
        case "Materials and equipment" -> !"Tax rate".equals(label) || !"0.0".equals(line.value());
        default -> true;
      };
    }

    private void steps(List<VworkJobSheet.Line> lines) throws IOException {
      var steps = new LinkedHashMap<String, String>();
      var completed = new LinkedHashMap<String, String>();
      var locations = new ArrayList<String>();
      for (var line : lines) {
        if ("Location".equals(line.section())) locations.add(line.label() + ": " + line.value());
        if (!"Job steps".equals(line.section())) continue;
        String label = line.label();
        if (label.endsWith(" / Name")) steps.put(label.substring(0, label.length() - 7), line.value());
        if (label.endsWith(" / Completed at")) completed.put(label.substring(0, label.length() - 15), line.value());
        if (label.contains(" / ") && locationField(fieldName(label)))
          locations.add(label + ": " + line.value());
        if (!label.contains(" / ")) steps.put(label, localTime(line.value()));
      }
      section("Steps", 36);
      for (var entry : steps.entrySet()) {
        ensure(22);
        rect(BODY_LEFT + 5, y + 3, 8, 11, new Color(0xDDDDDD), null);
        String time = completed.get(entry.getKey());
        paragraph(entry.getValue() + (time == null ? "" : "  " + localTime(time)), BODY_LEFT + 29);
      }
      if (locations.isEmpty()) {
        ensure(30);
        float top = y;
        String empty = "NO LOCATIONS TO DISPLAY.";
        float width = width(empty, regular, 10);
        text(empty, (RIGHT + LEFT - width) / 2, y + 20, regular, 10, new Color(0x666666));
        y += 30;
        sides(top, y);
      } else {
        for (String location : locations) paragraph(location);
      }
      endSection();
    }

    private static String fieldName(String label) {
      int separator = label.lastIndexOf(" / ");
      return separator < 0 ? label : label.substring(separator + 3);
    }

    private static boolean locationField(String field) {
      return List.of("Formatted address", "Lat", "Lng", "Latitude", "Longitude").contains(field);
    }

    private static boolean stepField(String field) {
      return "Name".equals(field) || "Completed at".equals(field) || locationField(field);
    }

    private void timing(String leftLabel, String leftValue, String rightLabel, String rightValue) throws IOException {
      float top = y;
      float leftEnd = timeCell(leftLabel, leftValue, BODY_LEFT, top);
      float rightEnd = timeCell(rightLabel, rightValue, 295, top);
      y = Math.max(leftEnd, rightEnd) + 6;
      sides(top, y);
    }

    private float timeCell(String label, String value, float x, float top) throws IOException {
      text(label, x, top + 15, regular, 10, INK);
      String display = value == null ? "" : localTime(value);
      var duration = java.util.regex.Pattern.compile("(\\d+)h (\\d+)m (\\d+)s").matcher(display);
      if (duration.matches()) {
        display = Long.parseLong(duration.group(1)) + " hours and " + Integer.parseInt(duration.group(2)) + " minutes";
        if (!"00".equals(duration.group(3))) display += " and " + Integer.parseInt(duration.group(3)) + " seconds";
      }
      var lines = wrap(display, regular, 10, 243);
      float height = Math.max(32, 14 + lines.size() * LEADING);
      rect(x, top + 24, 251, height, new Color(0xDDDDDD), null);
      for (int i = 0; i < lines.size(); i++) text(lines.get(i), x + 4, top + 35 + i * LEADING, regular, 10, INK);
      return top + 24 + height;
    }

    private void row(VworkJobSheet.Field leftField, VworkJobSheet.Field rightField) throws IOException {
      var left = cell(leftField);
      var right = cell(rightField);
      int parts = Math.max(left.parts(), right.parts());
      for (int part = 0; part < parts; part++) {
        float height = Math.max(left.height(part), right.height(part));
        ensure(height);
        sides(y, y + height);
        drawCell(left, part, BODY_LEFT, y + (height - left.height(part)) / 2);
        drawCell(right, part, BODY_LEFT + COLUMN + GAP, y + (height - right.height(part)) / 2);
        y += height;
      }
    }

    private record Cell(List<String> labels, List<String> values, PDImageXObject image, float width, float height) {
      private static final int LINES = 32;
      int parts() { return Math.max(1, (values.size() + LINES - 1) / LINES); }
      float labelHeight() { return Math.max(LABEL, 10 + labels.size() * LEADING); }
      float height(int part) {
        if (labels.isEmpty() || part >= parts()) return 0;
        int count = Math.min(LINES, values.size() - part * LINES);
        return Math.max(ROW, labelHeight() + 8 + count * LEADING + (part == 0 ? height : 0));
      }
    }

    private Cell cell(VworkJobSheet.Field field) throws IOException {
      if (field == null) return new Cell(List.of(), List.of(), null, 0, 0);
      var labels = wrap(field.label() + ":", regular, 10, COLUMN - 16);
      var values = wrap(localTime(field.value()), regular, 10, COLUMN - 16);
      if (field.image() == null) return new Cell(labels, values, null, 0, 0);
      var bitmap = resize(field.image().bytes(), pixels);
      try {
        var jpeg = JPEGFactory.createFromImage(doc, bitmap, quality);
        float scale = Math.min(98.4f / jpeg.getWidth(), 180f / jpeg.getHeight());
        return new Cell(labels, values, jpeg, scale * jpeg.getWidth(), scale * jpeg.getHeight());
      } finally { bitmap.flush(); }
    }

    private void drawCell(Cell cell, int part, float x, float top) throws IOException {
      if (cell.labels().isEmpty() || part >= cell.parts()) return;
      rect(x, top, COLUMN, cell.labelHeight(), BORDER, LABEL_FILL);
      for (int i = 0; i < cell.labels().size(); i++) text(cell.labels().get(i), x + 7, top + 15 + i * LEADING, regular, 10, INK);
      int start = part * Cell.LINES;
      int end = Math.min(start + Cell.LINES, cell.values().size());
      float body = top + cell.labelHeight();
      for (int i = start; i < end; i++) text(cell.values().get(i), x + 7, body + 12 + (i - start) * LEADING, regular, 10, INK);
      if (part == 0 && cell.image() != null)
        content.drawImage(cell.image(), x, pdfY(body + (end - start) * LEADING + cell.height()), cell.width(), cell.height());
    }

    private void paragraph(String value) throws IOException { paragraph(value, BODY_LEFT + 3); }

    private void paragraph(String value, float x) throws IOException {
      for (String line : wrap(value, regular, 10, RIGHT - x - 12)) {
        ensure(17);
        sides(y, y + 16);
        text(line, x, y + 12, regular, 10, INK);
        y += 16;
      }
    }

    private void page() throws IOException {
      close();
      if (doc.getNumberOfPages() >= 100) throw new TooLarge();
      var page = new PDPage(PDRectangle.A4);
      doc.addPage(page);
      content = new PDPageContentStream(doc, page);
      y = TOP;
    }

    private void ensure(float height) throws IOException { if (y + height > BOTTOM) page(); }

    private void section(String name, float body) throws IOException {
      ensure(30 + body);
      line(LEFT, y, RIGHT, y);
      float tab = width(name, bold, 9.2f) + 17;
      rect(LEFT, y, tab, 20, BORDER, new Color(0xF5F5F5));
      text(name, LEFT + 8, y + 14, bold, 9.2f, new Color(0x666666));
      sides(y, y + 25);
      y += 25;
    }

    private void endSection() throws IOException {
      line(LEFT, y, RIGHT, y);
      y += 5;
    }

    private void sides(float top, float bottom) throws IOException {
      if (top == bottom) return;
      line(LEFT, top, LEFT, bottom);
      line(RIGHT, top, RIGHT, bottom);
    }

    private void line(float x, float top, float endX, float endY) throws IOException {
      content.setStrokingColor(BORDER);
      content.setLineWidth(.6f);
      content.moveTo(x, pdfY(top));
      content.lineTo(endX, pdfY(endY));
      content.stroke();
    }

    private void rect(float x, float top, float w, float h, Color border, Color fill) throws IOException {
      content.setStrokingColor(border);
      content.setLineWidth(.6f);
      content.addRect(x, pdfY(top + h), w, h);
      if (fill == null) content.stroke();
      else {
        content.setNonStrokingColor(fill);
        content.fillAndStroke();
      }
    }

    private static float pdfY(float top) { return PDRectangle.A4.getHeight() - top; }

    private static float width(String value, PDFont font, float size) throws IOException {
      return font.getStringWidth(value) * size / 1000;
    }

    private static List<String> wrap(String value, PDFont font, float size, float max) throws IOException {
      var lines = new ArrayList<String>();
      if (value.isBlank()) return lines;
      for (String paragraph : value.split("\\R", -1)) {
        String line = encodable(paragraph.replace('\t', ' '), font);
        if (line.isEmpty()) lines.add("");
        while (!line.isEmpty()) {
          int cut = 0;
          float used = 0;
          while (cut < line.length()) {
            int next = line.offsetByCodePoints(cut, 1);
            used += width(line.substring(cut, next), font, size);
            if (used > max && cut > 0) break;
            cut = next;
          }
          int space = line.lastIndexOf(' ', cut - 1);
          if (cut < line.length() && space > 0) cut = space;
          lines.add(line.substring(0, cut));
          line = line.substring(cut).stripLeading();
        }
      }
      return lines;
    }

    private static String encodable(String value, PDFont font) {
      var clean = new StringBuilder();
      value.codePoints().filter(cp -> !Character.isISOControl(cp)).forEach(cp -> {
        String letter = Character.toString(cp);
        try { font.encode(letter); clean.append(letter); }
        catch (IOException | IllegalArgumentException unavailable) { clean.append('?'); }
      });
      return clean.toString();
    }

    private void rightText(String value, float x, float top, PDFont font, float size) throws IOException {
      text(value, x - width(value, font, size), top, font, size, Color.BLACK);
    }

    private void text(String value, float x, float top, PDFont font, float size, Color color) throws IOException {
      if (value.isEmpty()) return;
      content.beginText();
      content.setNonStrokingColor(color);
      content.setFont(font, size);
      content.newLineAtOffset(x, pdfY(top));
      content.showText(value);
      content.endText();
    }

    @Override public void close() throws IOException {
      if (content != null) {
        var previous = content;
        content = null;
        previous.close();
      }
    }
  }
}
