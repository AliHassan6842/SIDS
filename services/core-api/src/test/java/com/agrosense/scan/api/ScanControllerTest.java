package com.agrosense.scan.api;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.agrosense.scan.application.ScanService;
import com.agrosense.scan.domain.IdentificationMode;
import com.agrosense.shared.error.ApiException;
import com.agrosense.shared.error.GlobalExceptionHandler;
import com.agrosense.shared.security.CurrentUser;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.core.MethodParameter;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;
import org.springframework.web.multipart.MaxUploadSizeExceededException;

class ScanControllerTest {
    private ScanService scans;
    private MockMvc mvc;
    private UUID userId;

    @BeforeEach
    void setUp() {
        scans = mock(ScanService.class);
        userId = UUID.randomUUID();
        mvc = MockMvcBuilders.standaloneSetup(new ScanController(scans))
            .setControllerAdvice(new GlobalExceptionHandler())
            .setCustomArgumentResolvers(new HandlerMethodArgumentResolver() {
                @Override
                public boolean supportsParameter(MethodParameter parameter) {
                    return parameter.getParameterType().equals(CurrentUser.class);
                }

                @Override
                public Object resolveArgument(MethodParameter parameter, ModelAndViewContainer mavContainer,
                                              NativeWebRequest webRequest, WebDataBinderFactory binderFactory) {
                    return new CurrentUser(userId, "user@example.test");
                }
            })
            .build();
    }

    @Test
    void rejectsUnsupportedCropBeforePrivateAiCall() throws Exception {
        UUID cropId = UUID.randomUUID();
        when(scans.validate(eq(IdentificationMode.CROP_PEST), eq(cropId), any(), anyString())).thenThrow(
            new ApiException(HttpStatus.BAD_REQUEST, "UNSUPPORTED_CROP", "Crop is not supported by the current model.", false));

        mvc.perform(multipart("/api/v1/vision/validate-frame")
                .file(image()).param("cropId", cropId.toString()).requestAttr("requestId", "request-1"))
            .andExpect(status().isBadRequest())
            .andExpect(jsonPath("$.code").value("UNSUPPORTED_CROP"));

        verify(scans).validate(eq(IdentificationMode.CROP_PEST), eq(cropId), any(), eq("request-1"));
    }

    @Test
    void mapsMultipartLimitFailureToPayloadTooLarge() throws Exception {
        UUID cropId = UUID.randomUUID();
        when(scans.validate(eq(IdentificationMode.CROP_PEST), eq(cropId), any(), anyString())).thenThrow(new MaxUploadSizeExceededException(8));

        mvc.perform(multipart("/api/v1/vision/validate-frame")
                .file(image()).param("cropId", cropId.toString()).requestAttr("requestId", "request-2"))
            .andExpect(status().isPayloadTooLarge())
            .andExpect(jsonPath("$.code").value("IMAGE_TOO_LARGE"));
    }

    @Test
    void returnsJsonApiErrorWhenScanImageEndpointThrowsApiException() throws Exception {
        UUID scanId = UUID.randomUUID();
        when(scans.image(scanId, userId)).thenThrow(
            new ApiException(HttpStatus.NOT_FOUND, "IMAGE_NOT_FOUND", "Scan image was not found.", false));

        mvc.perform(get("/api/v1/scans/{scanId}/image", scanId)
                .accept(MediaType.IMAGE_JPEG)
                .requestAttr("requestId", "request-3"))
            .andExpect(status().isNotFound())
            .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
            .andExpect(jsonPath("$.code").value("IMAGE_NOT_FOUND"));
    }

    @Test
    void returnsJsonInternalErrorWhenScanImageEndpointThrowsUnexpectedException() throws Exception {
        UUID scanId = UUID.randomUUID();
        when(scans.image(scanId, userId)).thenThrow(new IllegalStateException("disk error"));

        mvc.perform(get("/api/v1/scans/{scanId}/image", scanId)
                .accept(MediaType.IMAGE_JPEG)
                .requestAttr("requestId", "request-4"))
            .andExpect(status().isInternalServerError())
            .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
            .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"));
    }

    private MockMultipartFile image() {
        return new MockMultipartFile("image", "capture.jpg", "image/jpeg", new byte[] {1, 2, 3});
    }
}
