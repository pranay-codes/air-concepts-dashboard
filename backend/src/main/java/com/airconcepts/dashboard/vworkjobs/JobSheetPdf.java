package com.airconcepts.dashboard.vworkjobs;

import com.airconcepts.dashboard.time.BusinessTime;
import com.airconcepts.dashboard.vwork.VworkJobSheet;
import java.awt.Color;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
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
import java.util.LinkedHashSet;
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
import org.springframework.stereotype.Component;

@Component
public class JobSheetPdf {
  public static final int MAX_BYTES = 10_000_000;
  private static final DateTimeFormatter NZ = DateTimeFormatter.ofPattern("d MMM uuuu, HH:mm z", Locale.forLanguageTag("en-NZ"))
      .withZone(BusinessTime.ZONE);
  private static final List<String> SECTION_ORDER = List.of("Job information", "Customer and asset information",
      "Job details", "Health and safety", "Materials and equipment", "Job notes", "Photos", "Job steps",
      "Location", "Proof of delivery");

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
      try (var pages = new Pages(doc, report.jobId(), NZ.format(generatedAt))) {
        pages.page();
        var sections = new LinkedHashSet<>(SECTION_ORDER);
        report.lines().forEach(line -> sections.add(line.section()));
        report.images().forEach(image -> sections.add(image.section()));
        for (String section : sections) {
          var lines = report.lines().stream().filter(line -> section.equals(line.section())).toList();
          var images = report.images().stream().filter(image -> section.equals(image.section())).toList();
          if (lines.isEmpty() && images.isEmpty()) continue;
          float minimum = lines.isEmpty() ? Pages.imageHeight(section) + 50 : 22;
          pages.heading(section, minimum);
          for (var line : lines) pages.field(line.label(), localTime(line.value()));
          for (var image : images) pages.image(image, pixels, quality);
        }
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
        var output = new BufferedImage(Math.max(1, (int) (width * scale)), Math.max(1, (int) (height * scale)),
            BufferedImage.TYPE_INT_RGB);
        var graphics = output.createGraphics();
        try {
          graphics.setColor(Color.WHITE);
          graphics.fillRect(0, 0, output.getWidth(), output.getHeight());
          graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
          graphics.drawImage(source, 0, 0, output.getWidth(), output.getHeight(), null);
        } finally { graphics.dispose(); source.flush(); }
        return output;
      } finally { reader.dispose(); }
    }
  }

  private static final class Pages implements AutoCloseable {
    private static final float LEFT = 42;
    private static final float WIDTH = PDRectangle.A4.getWidth() - 2 * LEFT;
    private static final Color INK = new Color(23, 36, 46);
    private static final Color TEAL = new Color(15, 107, 127);
    private final PDDocument doc;
    private final PDFont regular;
    private final PDFont bold = new PDType1Font(FontName.HELVETICA_BOLD);
    private final String job;
    private final String generated;
    private PDPageContentStream content;
    private float y;

    Pages(PDDocument doc, String job, String generated) throws IOException {
      this.doc = doc;
      this.job = job;
      this.generated = generated;
      try (var font = JobSheetPdf.class.getResourceAsStream("/org/apache/pdfbox/resources/ttf/LiberationSans-Regular.ttf")) {
        regular = font == null ? new PDType1Font(FontName.HELVETICA) : PDType0Font.load(doc, font);
      }
    }

    void page() throws IOException {
      close();
      if (doc.getNumberOfPages() >= 100) throw new TooLarge();
      var page = new PDPage(PDRectangle.A4);
      doc.addPage(page);
      content = new PDPageContentStream(doc, page);
      y = page.getMediaBox().getHeight() - 52;
      print("Job sheet " + job, bold, 22, y, INK);
      print("Generated " + generated, regular, 10, y - 19, INK);
      print("Page " + doc.getNumberOfPages(), regular, 9, 25, INK);
      y -= 48;
    }

    void heading(String title, float minimum) throws IOException {
      ensure(26 + minimum);
      content.setNonStrokingColor(new Color(231, 242, 245));
      content.addRect(LEFT - 5, y - 6, WIDTH + 10, 22);
      content.fill();
      print(encodable(title, bold), bold, 12, y, TEAL);
      y -= 26;
    }

    void field(String label, String value) throws IOException {
      lineWrap(label + ": " + value, 10);
      y -= 3;
    }

    void image(VworkJobSheet.Image image, int pixels, float quality) throws IOException {
      var bitmap = resize(image.bytes(), pixels);
      try {
        var jpeg = JPEGFactory.createFromImage(doc, bitmap, quality);
        float scale = Math.min(WIDTH / jpeg.getWidth(), imageHeight(image.section()) / jpeg.getHeight());
        float height = jpeg.getHeight() * scale;
        ensure(height + 50);
        lineWrap(image.label(), 11);
        ensure(height + 12);
        content.drawImage(jpeg, LEFT, y - height, jpeg.getWidth() * scale, height);
        y -= height + 18;
      } finally { bitmap.flush(); }
    }

    static float imageHeight(String section) { return "Proof of delivery".equals(section) ? 140f : 260f; }

    private void lineWrap(String value, float size) throws IOException {
      for (String paragraph : value.split("\\R", -1)) {
        String line = encodable(paragraph.replace('\t', ' '), regular);
        while (!line.isEmpty()) {
          int cut = 0;
          float width = 0;
          while (cut < line.length()) {
            int end = line.offsetByCodePoints(cut, 1);
            width += regular.getStringWidth(line.substring(cut, end)) * size / 1000;
            if (width > WIDTH) break;
            cut = end;
          }
          int space = line.lastIndexOf(' ', cut - 1);
          if (cut < line.length() && space > 0) cut = space;
          ensure(18);
          print(line.substring(0, cut), regular, size, y, INK);
          y -= 15;
          line = line.substring(cut).stripLeading();
        }
      }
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

    private void ensure(float height) throws IOException { if (y - height < 49) page(); }
    private void print(String value, PDFont font, float size, float baseline, Color color) throws IOException {
      content.beginText();
      content.setNonStrokingColor(color);
      content.setFont(font, size);
      content.newLineAtOffset(LEFT, baseline);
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
