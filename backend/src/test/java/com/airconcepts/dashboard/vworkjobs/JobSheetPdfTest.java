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
  @Test void readsExifRotationAndFallsBackForAnInvalidOffset() {
    byte[] jpeg = java.util.HexFormat.of().parseHex(
        "ffd8ffe1002245786966000049492a0008000000010012010300010000000600000000000000ffd9");
    assertThat(JobSheetPdf.jpegOrientation(jpeg)).isEqualTo(6);
    jpeg[16] = (byte) 0xff;
    assertThat(JobSheetPdf.jpegOrientation(jpeg)).isEqualTo(1);
  }

  @Test void continuesTheDetailsGridWithoutRepeatingTheLetterhead() throws Exception {
    var fields = java.util.stream.IntStream.rangeClosed(1, 75)
        .mapToObj(i -> new VworkJobSheet.Field("Photo slot " + i, "", null)).toList();
    var report = new VworkJobSheet("123", List.of(), List.of(), fields);
    try (var pdf = Loader.loadPDF(new JobSheetPdf().render(report, Instant.EPOCH))) {
      assertThat(pdf.getNumberOfPages()).isGreaterThan(2);
      var text = new PDFTextStripper().getText(pdf);
      assertThat(text).contains("Photo slot 1:", "Photo slot 75:", "vWork job ID: 123");
      assertThat(text.split("Job Sheet: 123", -1)).hasSize(2);
    }
  }

  @Test void rendersDynamicFieldsAndMultipleEmbeddedImages() throws Exception {
    var bytes = new ByteArrayOutputStream();
    ImageIO.write(new BufferedImage(900, 600, BufferedImage.TYPE_INT_RGB), "jpg", bytes);
    var photo = new VworkJobSheet.Image("Photos", "Before", bytes.toByteArray());
    var after = new VworkJobSheet.Image("Photos", "After", bytes.toByteArray());
    var after2 = new VworkJobSheet.Image("Photos", "After 2", bytes.toByteArray());
    var report = new VworkJobSheet("123", List.of(
        new VworkJobSheet.Line("Job information", "Third party id", "QU-123"),
        new VworkJobSheet.Line("Job information", "Worker name", "Test worker"),
        new VworkJobSheet.Line("Job information", "Description", "Service call"),
        new VworkJobSheet.Line("Job information", "Service outcome", "Supply restored"),
        new VworkJobSheet.Line("Customer and asset information", "Customer contact name", "Test contact"),
        new VworkJobSheet.Line("Job steps", "Step 1 / Location / Latitude", "-36.8"),
        new VworkJobSheet.Line("Job details", "A different template field", "Checked"),
        new VworkJobSheet.Line("Job steps", "Completed at", "2026-12-07T00:00:00Z")),
        List.of(photo, after, after2), List.of(new VworkJobSheet.Field("A different template field", "Checked", null),
            new VworkJobSheet.Field("Before", "", photo), new VworkJobSheet.Field("After", "", after),
            new VworkJobSheet.Field("After 2", "", after2), new VworkJobSheet.Field("Empty photo slot", "", null)));
    try (var pdf = Loader.loadPDF(new JobSheetPdf().render(report, Instant.parse("2026-12-07T00:00:00Z")))) {
      assertThat(new PDFTextStripper().getText(pdf)).contains("Job Sheet: QU-123", "Assigned to: Test worker",
          "Job Information", "Actual start time:", "Planned Duration:", "A different template field:", "Empty photo slot:",
          "Steps", "Latitude: -36.8", "Proof of delivery", "Service outcome: Supply restored",
          "Customer contact name: Test contact", "Ran at:").doesNotContain("Page 1", "Third party id:");
      int images = 0;
      for (var page : pdf.getPages()) for (var name : page.getResources().getXObjectNames()) {
        if (page.getResources().isImageXObject(name)) images++;
      }
      assertThat(images).isEqualTo(4);
    }
  }
}
