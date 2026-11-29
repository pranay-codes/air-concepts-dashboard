package com.airconcepts.dashboard.web;

import static org.assertj.core.api.Assertions.assertThat;
import java.util.Arrays;
import org.junit.jupiter.api.Test;
import org.springframework.web.bind.annotation.RequestPart;

class ForecastExportUploadLimitTest {
  @Test void frUc04_exportDoesNotAcceptAnUploadedWorkbook() throws Exception {
    var method=ForecastGridExportController.class.getMethod("export",org.springframework.security.oauth2.jwt.Jwt.class,java.util.UUID.class,String.class);
    assertThat(Arrays.stream(method.getParameterAnnotations()).flatMap(Arrays::stream)).noneMatch(annotation->annotation.annotationType().equals(RequestPart.class));
    assertThat(method.getParameterCount()).isEqualTo(3);
  }
}
