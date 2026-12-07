package com.airconcepts.dashboard.vworkjobs;

import static org.assertj.core.api.Assertions.assertThat;

import com.airconcepts.dashboard.vwork.VworkJobSheet;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.time.Instant;
import java.util.List;
import javax.imageio.ImageIO;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;

class JobSheetPdfTest {
  @Test void rendersDynamicFieldsAndMultipleEmbeddedImages() throws Exception {
    var bytes = new ByteArrayOutputStream();
    ImageIO.write(new BufferedImage(900, 600, BufferedImage.TYPE_INT_RGB), "jpg", bytes);
    var report = new VworkJobSheet("123", List.of(
        new VworkJobSheet.Line("Job information", "Description", "Service call"),
        new VworkJobSheet.Line("Job details", "A different template field", "Checked"),
        new VworkJobSheet.Line("Job steps", "Completed at", "2026-12-07T00:00:00Z")),
        List.of(new VworkJobSheet.Image("Photos", "Before", bytes.toByteArray()),
            new VworkJobSheet.Image("Photos", "After", bytes.toByteArray()),
            new VworkJobSheet.Image("Photos", "After 2", bytes.toByteArray())));
    try (var pdf = Loader.loadPDF(new JobSheetPdf().render(report, Instant.parse("2026-12-07T00:00:00Z")))) {
      assertThat(pdf.getNumberOfPages()).isGreaterThan(1);
      assertThat(new PDFTextStripper().getText(pdf)).contains("Job sheet 123", "A different template field", "NZDT", "After 2");
      int images = 0;
      for (var page : pdf.getPages()) for (var name : page.getResources().getXObjectNames()) {
        if (page.getResources().isImageXObject(name)) images++;
      }
      assertThat(images).isEqualTo(3);
    }
  }
}
