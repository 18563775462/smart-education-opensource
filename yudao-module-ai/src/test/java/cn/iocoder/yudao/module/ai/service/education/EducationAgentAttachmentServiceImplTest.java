package cn.iocoder.yudao.module.ai.service.education;

import cn.iocoder.yudao.framework.common.exception.ServiceException;
import cn.iocoder.yudao.module.ai.dal.dataobject.education.AiEducationAgentAttachmentDO;
import cn.iocoder.yudao.module.ai.dal.mysql.education.AiEducationAgentAttachmentMapper;
import cn.iocoder.yudao.module.infra.service.file.FileService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.util.ReflectionTestUtils;

import java.nio.charset.StandardCharsets;
import java.io.ByteArrayOutputStream;
import java.util.List;
import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class EducationAgentAttachmentServiceImplTest {

    private final AiEducationAgentAttachmentMapper mapper = mock(AiEducationAgentAttachmentMapper.class);
    private final FileService fileService = mock(FileService.class);
    private final EducationAgentAttachmentServiceImpl service = new EducationAgentAttachmentServiceImpl();

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(service, "attachmentMapper", mapper);
        ReflectionTestUtils.setField(service, "fileService", fileService);
    }


    @Test
    void contentRequiresOwnedAttachmentAndNeverFetchesUntrustedPublicUrl() throws Exception {
        when(mapper.selectListByIdsAndUser(List.of(9L), 7L)).thenReturn(List.of(
                new AiEducationAgentAttachmentDO().setId(9L).setUserId(7L).setFileId(101L)
                        .setMimeType("image/png").setUrl("http://untrusted.invalid/private")));
        var stored = new cn.iocoder.yudao.module.infra.dal.dataobject.file.FileDO();
        stored.setId(101L); stored.setConfigId(2L); stored.setPath("education-agent/test.png");
        when(fileService.getFile(101L)).thenReturn(stored);
        when(fileService.getFileContent(2L, "education-agent/test.png")).thenReturn(new byte[]{1, 2, 3});
        assertThat(service.readForProcessing(9L, 7L).bytes()).containsExactly((byte) 1, (byte) 2, (byte) 3);
        when(mapper.selectListByIdsAndUser(List.of(9L), 8L)).thenReturn(List.of());
        assertThatThrownBy(() -> service.readForProcessing(9L, 8L)).isInstanceOf(ServiceException.class);
        verify(fileService, times(1)).getFileContent(anyLong(), anyString());
    }

    @Test
    void whiteboardSelectionsWithTheSameNameUseDifferentStoragePaths() {
        String name = "whiteboard-selection-23-1.png";
        byte[] png = Base64.getDecoder().decode(
                "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+/lXQAAAAASUVORK5CYII=");
        when(fileService.createFileWithResult(any(byte[].class), eq(name), anyString(), eq("image/png")))
                .thenReturn(new FileService.FileUploadResult(101L, "https://example.invalid/crop.png"),
                        new FileService.FileUploadResult(102L, "https://example.invalid/crop2.png"));
        var file = new MockMultipartFile("file", name, "image/png", png);
        service.upload(file, 7L);
        service.upload(file, 7L);
        var paths = ArgumentCaptor.forClass(String.class);
        verify(fileService, times(2)).createFileWithResult(eq(png), eq(name), paths.capture(), eq("image/png"));
        assertThat(paths.getAllValues()).allMatch(path -> path.startsWith("education-agent/whiteboard-selection/"));
        assertThat(paths.getAllValues()).doesNotHaveDuplicates();
    }

    @Test
    void shouldParseAndStoreTextAttachment() {
        when(fileService.createFileWithResult(any(byte[].class), eq("policy.txt"), eq("education-agent"), anyString()))
                .thenReturn(new FileService.FileUploadResult(101L, "http://localhost/files/policy.txt"));
        doAnswer(invocation -> {
            AiEducationAgentAttachmentDO value = invocation.getArgument(0);
            value.setId(9L);
            return 1;
        }).when(mapper).insert(any(AiEducationAgentAttachmentDO.class));

        var result = service.upload(new MockMultipartFile("file", "policy.txt", "text/plain",
                "教师调课需要教务审批".getBytes(StandardCharsets.UTF_8)), 7L);

        assertThat(result.getId()).isEqualTo(9L);
        assertThat(result.getKind()).isEqualTo(AiEducationAgentAttachmentDO.KIND_DOCUMENT);
        assertThat(result.getTextExtracted()).isTrue();
        var captor = org.mockito.ArgumentCaptor.forClass(AiEducationAgentAttachmentDO.class);
        verify(mapper).insert(captor.capture());
        assertThat(captor.getValue().getFileId()).isEqualTo(101L);
    }

    @Test
    void shouldRejectAttachmentOutsideCurrentUser() {
        when(mapper.selectListByIdsAndUser(List.of(99L), 7L)).thenReturn(List.of());

        assertThatThrownBy(() -> service.prepare(List.of(99L), 7L, "总结附件"))
                .isInstanceOf(ServiceException.class)
                .hasMessageContaining("不属于当前账号");
    }

    @Test
    void boundOwnedAttachmentCanBeReadForInferenceButNotRebound() {
        var attachment = new AiEducationAgentAttachmentDO().setId(99L).setUserId(7L)
                .setMessageId(22L).setName("scores.csv").setKind(AiEducationAgentAttachmentDO.KIND_DOCUMENT)
                .setExtractedText("数学成绩86").setUrl("http://localhost/a,b.csv");
        when(mapper.selectListByIdsAndUser(List.of(99L), 7L)).thenReturn(List.of(attachment));
        assertThat(service.prepareForInference(List.of(99L), 7L, "读取成绩").userMessage().getText())
                .contains("数学成绩86");
        assertThatThrownBy(() -> service.prepare(List.of(99L), 7L, "重新绑定"))
                .isInstanceOf(ServiceException.class);
        when(mapper.selectListByIdsAndUser(List.of(99L), 8L)).thenReturn(List.of());
        assertThatThrownBy(() -> service.prepareForInference(List.of(99L), 8L, "越权读取"))
                .isInstanceOf(ServiceException.class).hasMessageContaining("不属于当前账号");
    }

    @Test
    void shouldRejectExecutableExtension() {
        MockMultipartFile file = new MockMultipartFile("file", "payload.exe",
                "application/octet-stream", new byte[]{1, 2, 3});

        assertThatThrownBy(() -> service.upload(file, 7L))
                .isInstanceOf(ServiceException.class)
                .hasMessageContaining("不支持");
        verifyNoInteractions(fileService);
    }

    @Test
    void shouldExtractSpreadsheetAsRowsAndCells() throws Exception {
        byte[] spreadsheet;
        try (var workbook = new XSSFWorkbook(); var output = new ByteArrayOutputStream()) {
            var sheet = workbook.createSheet("数学成绩");
            var header = sheet.createRow(0);
            header.createCell(0).setCellValue("学号");
            header.createCell(1).setCellValue("姓名");
            header.createCell(2).setCellValue("成绩");
            var student = sheet.createRow(1);
            student.createCell(0).setCellValue("2026001");
            student.createCell(1).setCellValue("张三");
            student.createCell(2).setCellValue(95);
            workbook.write(output);
            spreadsheet = output.toByteArray();
        }
        when(fileService.createFileWithResult(any(byte[].class), eq("scores.xlsx"), eq("education-agent"), anyString()))
                .thenReturn(new FileService.FileUploadResult(102L, "http://localhost/files/scores.xlsx"));
        doAnswer(invocation -> {
            AiEducationAgentAttachmentDO value = invocation.getArgument(0);
            value.setId(10L);
            return 1;
        }).when(mapper).insert(any(AiEducationAgentAttachmentDO.class));

        service.upload(new MockMultipartFile("file", "scores.xlsx",
                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", spreadsheet), 7L);

        var captor = org.mockito.ArgumentCaptor.forClass(AiEducationAgentAttachmentDO.class);
        verify(mapper).insert(captor.capture());
        assertThat(captor.getValue().getExtractedText())
                .contains("[工作表 1：数学成绩]", "R1\t学号\t姓名\t成绩", "R2\t2026001\t张三\t95");
    }

    @Test
    void shouldExtractQuotedCsvAsStructuredRows() {
        when(fileService.createFileWithResult(any(byte[].class), eq("scores.csv"), eq("education-agent"), anyString()))
                .thenReturn(new FileService.FileUploadResult(103L, "http://localhost/files/scores.csv"));
        doAnswer(invocation -> {
            AiEducationAgentAttachmentDO value = invocation.getArgument(0);
            value.setId(11L);
            return 1;
        }).when(mapper).insert(any(AiEducationAgentAttachmentDO.class));

        service.upload(new MockMultipartFile("file", "scores.csv", "text/csv",
                "学号,姓名,备注\n2026002,李四,\"数学,待复核\"".getBytes(StandardCharsets.UTF_8)), 7L);

        var captor = org.mockito.ArgumentCaptor.forClass(AiEducationAgentAttachmentDO.class);
        verify(mapper).insert(captor.capture());
        assertThat(captor.getValue().getExtractedText())
                .contains("[结构化 CSV：scores.csv]", "R1\t学号\t姓名\t备注", "R2\t2026002\t李四\t数学,待复核");
    }

    @Test
    void shouldDeleteStoredFileBeforeConversationAttachmentMetadata() throws Exception {
        var attachment = new AiEducationAgentAttachmentDO().setId(20L).setFileId(120L).setConversationId(30L);
        when(mapper.selectListByConversationId(30L)).thenReturn(List.of(attachment));

        service.deleteByConversationId(30L);

        var order = inOrder(fileService, mapper);
        order.verify(fileService).deleteFile(120L);
        order.verify(mapper).deleteById(20L);
    }

    @Test
    void shouldRollbackStoredFileWhenAttachmentMetadataInsertFails() throws Exception {
        when(fileService.createFileWithResult(any(byte[].class), eq("policy.txt"), eq("education-agent"), anyString()))
                .thenReturn(new FileService.FileUploadResult(121L, "http://localhost/files/policy.txt"));
        doThrow(new IllegalStateException("database unavailable"))
                .when(mapper).insert(any(AiEducationAgentAttachmentDO.class));

        assertThatThrownBy(() -> service.upload(new MockMultipartFile("file", "policy.txt", "text/plain",
                "教师调课需要教务审批".getBytes(StandardCharsets.UTF_8)), 7L))
                .isInstanceOf(ServiceException.class)
                .hasMessageContaining("处理失败");

        verify(fileService).deleteFile(121L);
    }

    @Test
    void shouldCleanupExpiredUnboundStoredFiles() throws Exception {
        var attachment = new AiEducationAgentAttachmentDO().setId(21L).setFileId(122L);
        when(mapper.selectUnboundBefore(any(), eq(200))).thenReturn(List.of(attachment));

        service.cleanupExpiredUnboundAttachments();

        var order = inOrder(fileService, mapper);
        order.verify(fileService).deleteFile(122L);
        order.verify(mapper).deleteById(21L);
    }

}
