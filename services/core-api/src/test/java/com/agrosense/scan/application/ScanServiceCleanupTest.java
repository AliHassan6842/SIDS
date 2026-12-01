package com.agrosense.scan.application;

import static com.agrosense.ai.AiContracts.*;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

import com.agrosense.ai.AiClient;
import com.agrosense.ai.AiResponseValidator;
import com.agrosense.catalog.api.CatalogDtos.CropResponse;
import com.agrosense.catalog.infrastructure.CatalogRepository;
import com.agrosense.scan.infrastructure.ScanRepository;
import com.agrosense.scan.domain.IdentificationMode;
import com.agrosense.shared.error.ApiException;
import com.agrosense.storage.ImageSanitizer;
import com.agrosense.storage.PrivateImageStorage;
import java.util.Optional;
import java.time.OffsetDateTime;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.mock.web.MockMultipartFile;

@ExtendWith(MockitoExtension.class)
class ScanServiceCleanupTest {
    @Mock CatalogRepository catalog;
    @Mock ScanRepository scans;
    @Mock ImageSanitizer sanitizer;
    @Mock PrivateImageStorage storage;
    @Mock AiClient ai;
    private ScanService service;
    private UUID cropId;
    private UUID userId;
    private MockMultipartFile upload;
    private byte[] sanitized;

    @BeforeEach
    void setUp() {
        service = new ScanService(catalog, scans, sanitizer, storage, ai, new AiResponseValidator());
        cropId = UUID.randomUUID();
        userId = UUID.randomUUID();
        upload = new MockMultipartFile("image", "capture.jpg", "image/jpeg", new byte[] {1});
        sanitized = new byte[] {2};
        lenient().when(catalog.cropById(cropId)).thenReturn(Optional.of(new CropResponse(cropId, "rice", "Rice")));
        lenient().when(sanitizer.sanitize(upload)).thenReturn(sanitized);
        lenient().when(storage.save(eq(userId), any(UUID.class), same(sanitized))).thenReturn("new/image-key.jpg");
    }

    @Test
    void removesNewlySavedImageWhenAiCallFails() {
        when(ai.identify(sanitized, "CROP_PEST", "rice", "request-1"))
            .thenThrow(new ApiException(HttpStatus.SERVICE_UNAVAILABLE, "AI_SERVICE_UNAVAILABLE", "Unavailable", true));

        assertThatThrownBy(() -> service.create(userId, cropId, upload, "request-1"))
            .isInstanceOf(ApiException.class);

        verify(storage).delete("new/image-key.jpg");
        verifyNoInteractions(scans);
    }

    @Test
    void removesNewlySavedImageWhenPersistenceFails() {
        IdentifyResponse response = new IdentifyResponse("UNKNOWN", "LOW_CONFIDENCE", null,
            new Model("sids-rice-pest-detector", "1.0.0", "sids-rice-pest-detection-v1.1"));
        when(ai.identify(sanitized, "CROP_PEST", "rice", "request-1")).thenReturn(response);
        doThrow(new RuntimeException("database unavailable")).when(scans)
            .insert(any(UUID.class), eq(userId), eq(IdentificationMode.CROP_PEST), eq(cropId),
                eq("new/image-key.jpg"), eq(false), same(response), isNull());

        assertThatThrownBy(() -> service.create(userId, cropId, upload, "request-1"))
            .isInstanceOf(RuntimeException.class).hasMessage("database unavailable");

        verify(storage).delete("new/image-key.jpg");
    }

    @Test
    void enforcesModeCropRulesBeforeImageProcessing() {
        assertThatThrownBy(() -> service.validate(IdentificationMode.CROP_PEST, null, upload, "request-1"))
            .isInstanceOf(ApiException.class)
            .satisfies(error -> org.assertj.core.api.Assertions.assertThat(((ApiException) error).code()).isEqualTo("CROP_REQUIRED"));
        assertThatThrownBy(() -> service.validate(IdentificationMode.GENERAL_INSECT, cropId, upload, "request-1"))
            .isInstanceOf(ApiException.class)
            .satisfies(error -> org.assertj.core.api.Assertions.assertThat(((ApiException) error).code()).isEqualTo("CROP_NOT_ALLOWED"));
        verifyNoInteractions(sanitizer);
    }

    @Test
    void generalInsectCannotBecomeKnownWithoutPromotedGeneralCatalog() {
        IdentifyResponse identified = new IdentifyResponse("IDENTIFIED", null,
            new Prediction("household-beetle", 0.99, null),
            new Model("future-general-model", "0.1.0", "research-only"));
        when(ai.identify(sanitized, "GENERAL_INSECT", null, "request-1")).thenReturn(identified);
        when(catalog.generalInsectId("household-beetle")).thenReturn(null);
        when(scans.get(any(UUID.class), eq(userId))).thenAnswer(invocation -> {
            UUID id = invocation.getArgument(0);
            return Optional.of(new ScanRepository.Row(id, userId, IdentificationMode.GENERAL_INSECT,
                null, null, null, null, false, "new/image-key.jpg", "UNKNOWN", OffsetDateTime.now(),
                null, null, null, null, null, null, "CLASS_UNCERTAIN",
                true, OffsetDateTime.now(), "NOT_SUBMITTED"));
        });

        var result = service.create(userId, IdentificationMode.GENERAL_INSECT, null, true, upload, "request-1");

        verify(scans).insert(any(UUID.class), eq(userId), eq(IdentificationMode.GENERAL_INSECT), isNull(),
            eq("new/image-key.jpg"), eq(true), argThat(aiResult -> "UNKNOWN".equals(aiResult.status())
                && "CLASS_UNCERTAIN".equals(aiResult.reason()) && aiResult.prediction() == null), isNull());
        org.assertj.core.api.Assertions.assertThat(result.status()).isEqualTo("UNKNOWN");
        org.assertj.core.api.Assertions.assertThat(result.crop()).isNull();
        org.assertj.core.api.Assertions.assertThat(result.pest()).isNull();
    }

    @Test
    void generalInsectAcceptsSupportedGeneralCatalogClass() {
        UUID mosquitoId = UUID.randomUUID();
        IdentifyResponse identified = new IdentifyResponse("IDENTIFIED", null,
            new Prediction("mosquito", 0.98, null),
            new Model("sids-general-insect-classifier", "1.0.0", "sids-general-insect-classification-v1.2"));
        when(ai.identify(sanitized, "GENERAL_INSECT", null, "request-1")).thenReturn(identified);
        when(catalog.generalInsectId("mosquito")).thenReturn(mosquitoId);
        when(scans.get(any(UUID.class), eq(userId))).thenAnswer(invocation -> {
            UUID id = invocation.getArgument(0);
            return Optional.of(new ScanRepository.Row(id, userId, IdentificationMode.GENERAL_INSECT,
                null, null, null, null, false, "new/image-key.jpg", "IDENTIFIED", OffsetDateTime.now(),
                "mosquito", 0.98, null, "sids-general-insect-classifier", "1.0.0",
                "sids-general-insect-classification-v1.2", null, false, null, "NOT_SUBMITTED"));
        });

        var result = service.create(userId, IdentificationMode.GENERAL_INSECT, null, false, upload, "request-1");

        verify(scans).insert(any(UUID.class), eq(userId), eq(IdentificationMode.GENERAL_INSECT), isNull(),
            eq("new/image-key.jpg"), eq(false), same(identified), eq(mosquitoId));
        org.assertj.core.api.Assertions.assertThat(result.status()).isEqualTo("IDENTIFIED");
        org.assertj.core.api.Assertions.assertThat(result.confidence()).isEqualTo(0.98);
    }

    @Test
    void generalInsectMatchesConfidentSpecificCropPestAcrossCrops() {
        UUID whiteflyId = UUID.randomUUID();
        IdentifyResponse identified = new IdentifyResponse("IDENTIFIED", null,
            new Prediction("cotton-whitefly", 0.84, new BoundingBox(0.1, 0.2, 0.3, 0.3)),
            new Model("sids-rice-pest-detector", "1.0.0", "sids-rice-pest-detection-v1.3"));
        when(ai.identify(sanitized, "GENERAL_INSECT", null, "request-1")).thenReturn(identified);
        when(catalog.generalInsectId("cotton-whitefly")).thenReturn(null);
        when(catalog.cropPestId("cotton-whitefly")).thenReturn(whiteflyId);
        when(scans.get(any(UUID.class), eq(userId))).thenAnswer(invocation -> {
            UUID id = invocation.getArgument(0);
            return Optional.of(new ScanRepository.Row(id, userId, IdentificationMode.GENERAL_INSECT,
                null, null, null, null, false, "new/image-key.jpg", "IDENTIFIED", OffsetDateTime.now(),
                "cotton-whitefly", 0.84, new BoundingBox(0.1, 0.2, 0.3, 0.3), "sids-rice-pest-detector", "1.0.0",
                "sids-rice-pest-detection-v1.3", null, false, null, "NOT_SUBMITTED"));
        });

        var result = service.create(userId, IdentificationMode.GENERAL_INSECT, null, false, upload, "request-1");

        verify(scans).insert(any(UUID.class), eq(userId), eq(IdentificationMode.GENERAL_INSECT), isNull(),
            eq("new/image-key.jpg"), eq(false), same(identified), eq(whiteflyId));
        org.assertj.core.api.Assertions.assertThat(result.status()).isEqualTo("IDENTIFIED");
        org.assertj.core.api.Assertions.assertThat(result.crop()).isNull();
    }

    @Test
    void generalInsectRejectsLowConfidenceSpecificCropPestAsUncertain() {
        IdentifyResponse identified = new IdentifyResponse("IDENTIFIED", null,
            new Prediction("cotton-whitefly", 0.62, new BoundingBox(0.1, 0.2, 0.3, 0.3)),
            new Model("sids-rice-pest-detector", "1.0.0", "sids-rice-pest-detection-v1.3"));
        when(ai.identify(sanitized, "GENERAL_INSECT", null, "request-1")).thenReturn(identified);
        when(catalog.generalInsectId("cotton-whitefly")).thenReturn(null);
        when(scans.get(any(UUID.class), eq(userId))).thenAnswer(invocation -> {
            UUID id = invocation.getArgument(0);
            return Optional.of(new ScanRepository.Row(id, userId, IdentificationMode.GENERAL_INSECT,
                null, null, null, null, false, "new/image-key.jpg", "UNKNOWN", OffsetDateTime.now(),
                null, null, null, "sids-rice-pest-detector", "1.0.0",
                "sids-rice-pest-detection-v1.3", "CLASS_UNCERTAIN", false, null, "NOT_SUBMITTED"));
        });

        var result = service.create(userId, IdentificationMode.GENERAL_INSECT, null, false, upload, "request-1");

        verify(catalog, never()).cropPestId("cotton-whitefly");
        verify(scans).insert(any(UUID.class), eq(userId), eq(IdentificationMode.GENERAL_INSECT), isNull(),
            eq("new/image-key.jpg"), eq(false), argThat(aiResult -> "UNKNOWN".equals(aiResult.status())
                && "CLASS_UNCERTAIN".equals(aiResult.reason()) && aiResult.prediction() == null), isNull());
        org.assertj.core.api.Assertions.assertThat(result.status()).isEqualTo("UNKNOWN");
    }

    @Test
    void generalInsectPreservesImageRejectionWithoutRiceModelMetadata() {
        IdentifyResponse rejected = new IdentifyResponse("REJECTED_IMAGE", "TOO_BLURRY", null,
            new Model("rice-only-model", "1.0.0", "rice-v1"));
        when(ai.identify(sanitized, "GENERAL_INSECT", null, "request-1")).thenReturn(rejected);
        when(scans.get(any(UUID.class), eq(userId))).thenAnswer(invocation -> {
            UUID id = invocation.getArgument(0);
            return Optional.of(new ScanRepository.Row(id, userId, IdentificationMode.GENERAL_INSECT,
                null, null, null, null, false, "new/image-key.jpg", "REJECTED_IMAGE", OffsetDateTime.now(),
                null, null, null, null, null, null, "TOO_BLURRY", false, null, "NOT_SUBMITTED"));
        });

        var result = service.create(userId, IdentificationMode.GENERAL_INSECT, null, false, upload, "request-1");

        verify(scans).insert(any(UUID.class), eq(userId), eq(IdentificationMode.GENERAL_INSECT), isNull(),
            eq("new/image-key.jpg"), eq(false), argThat(aiResult -> "REJECTED_IMAGE".equals(aiResult.status())
                && "TOO_BLURRY".equals(aiResult.reason()) && aiResult.model() == null), isNull());
        org.assertj.core.api.Assertions.assertThat(result.status()).isEqualTo("REJECTED_IMAGE");
        org.assertj.core.api.Assertions.assertThat(result.reason()).isEqualTo("TOO_BLURRY");
        org.assertj.core.api.Assertions.assertThat(result.model()).isNull();
    }
}
