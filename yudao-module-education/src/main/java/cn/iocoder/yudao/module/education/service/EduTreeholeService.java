package cn.iocoder.yudao.module.education.service;

import cn.hutool.core.util.IdUtil;
import cn.hutool.core.util.StrUtil;
import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils;
import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import cn.iocoder.yudao.module.education.controller.admin.vo.*;
import cn.iocoder.yudao.module.education.dal.dataobject.*;
import cn.iocoder.yudao.module.education.dal.mysql.*;
import cn.iocoder.yudao.module.infra.dal.dataobject.file.FileDO;
import cn.iocoder.yudao.module.infra.framework.file.core.utils.FileTypeUtils;
import cn.iocoder.yudao.module.infra.service.file.FileService;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;

import static cn.iocoder.yudao.framework.common.exception.util.ServiceExceptionUtil.exception;
import static cn.iocoder.yudao.module.education.enums.ErrorCodeConstants.*;

/**
 * 学生专属匿名树洞。
 *
 * <p>所有入口先从登录账号反查学生档案。教师、管理员和家长即使拥有通用菜单权限，
 * 也无法读取正文、评论或媒体。真实 studentId 只在服务端参与归属校验，绝不进入响应。</p>
 */
@Service
public class EduTreeholeService {

    private static final DateTimeFormatter POST_NO_TIME = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");
    private static final Set<String> URGENT_TERMS = Set.of("自杀", "不想活", "结束生命", "自残", "割腕", "跳楼");
    private static final long IMAGE_MAX_BYTES = 10L * 1024 * 1024;
    private static final long VIDEO_MAX_BYTES = 100L * 1024 * 1024;
    private static final Set<String> IMAGE_MIME_TYPES = Set.of(
            "image/jpeg", "image/png", "image/webp", "image/gif", "image/heic", "image/heif");
    private static final Set<String> VIDEO_MIME_TYPES = Set.of(
            "video/mp4", "video/webm", "video/quicktime");

    @Resource private EduTreeholePostMapper treeholePostMapper;
    @Resource private EduTreeholeMediaMapper mediaMapper;
    @Resource private EduTreeholeCommentMapper commentMapper;
    @Resource private EduPsychWarningMapper warningMapper;
    @Resource private EduStudentMapper studentMapper;
    @Resource private EduManagementService managementService;
    @Resource private FileService fileService;

    public PageResult<EduTreeholeRespVO> getPage(EduTreeholePageReqVO reqVO) {
        EduStudentDO student = requireCurrentStudent();
        PageResult<EduTreeholePostDO> page = treeholePostMapper.selectStudentPage(
                reqVO, student.getSchoolId(), student.getId());
        return new PageResult<>(page.getList().stream().map(post -> toResp(post, student)).toList(), page.getTotal());
    }

    public EduTreeholeRespVO get(Long id) {
        EduStudentDO student = requireCurrentStudent();
        return toResp(validateReadable(id, student), student);
    }

    @Transactional(rollbackFor = Exception.class)
    public Long create(EduTreeholeCreateReqVO reqVO) {
        EduStudentDO student = requireCurrentStudent();
        List<MediaFile> mediaFiles = validateMediaFiles(reqVO.getMediaFileIds());
        String content = reqVO.getContent().trim();
        boolean urgent = containsUrgentTerm(content);
        EduTreeholePostDO post = new EduTreeholePostDO();
        post.setSchoolId(student.getSchoolId());
        post.setStudentId(student.getId());
        post.setPostNo("TH" + LocalDateTime.now().format(POST_NO_TIME)
                + IdUtil.fastSimpleUUID().substring(0, 8).toUpperCase(Locale.ROOT));
        post.setAnonymousCode(randomAlias("匿名树苗"));
        post.setCategory(reqVO.getCategory().trim());
        post.setContentText(content);
        post.setContentLevel(urgent ? 3 : 0);
        post.setShareMode(reqVO.getShareMode());
        post.setShareStatus(urgent ? 2 : Objects.equals(reqVO.getShareMode(), 2) ? 1 : 0);
        post.setRiskLevel(urgent ? 3 : 0);
        post.setAuditStatus(urgent ? 2 : 1);
        post.setVisibleFlag(!urgent);
        post.setCommentCount(0);
        post.setAllowComment(true);
        post.setPostedTime(LocalDateTime.now());
        treeholePostMapper.insert(post);
        insertMedia(post, mediaFiles);
        if (urgent) createWarningIfAbsent(post.getStudentId(), post.getSchoolId(), 2, post.getId(),
                3, "树洞内容触发安全关怀规则（正文保持匿名隔离）");
        return post.getId();
    }

    @Transactional(rollbackFor = Exception.class)
    public void delete(Long id) {
        EduStudentDO student = requireCurrentStudent();
        EduTreeholePostDO post = getPostInSchool(id, student.getSchoolId());
        if (!Objects.equals(post.getStudentId(), student.getId())) throw exception(TREEHOLE_NOT_EXISTS);
        treeholePostMapper.deleteById(id);
    }

    public PageResult<EduTreeholeCommentRespVO> getCommentPage(EduTreeholeCommentPageReqVO reqVO) {
        EduStudentDO student = requireCurrentStudent();
        EduTreeholePostDO post = validateReadable(reqVO.getPostId(), student);
        PageResult<EduTreeholeCommentDO> page = commentMapper.selectVisiblePage(reqVO, student.getSchoolId());
        return new PageResult<>(page.getList().stream().map(item -> toCommentResp(item, post, student)).toList(),
                page.getTotal());
    }

    @Transactional(rollbackFor = Exception.class)
    public Long createComment(EduTreeholeCommentCreateReqVO reqVO) {
        EduStudentDO student = requireCurrentStudent();
        EduTreeholePostDO post = validateReadable(reqVO.getPostId(), student);
        if (!Boolean.TRUE.equals(post.getAllowComment())) {
            throw exception(TREEHOLE_COMMENT_INVALID, "该树洞已关闭评论");
        }
        String content = reqVO.getContent().trim();
        boolean urgent = containsUrgentTerm(content);
        EduTreeholeCommentDO comment = new EduTreeholeCommentDO();
        comment.setSchoolId(student.getSchoolId());
        comment.setPostId(post.getId());
        comment.setStudentId(student.getId());
        comment.setParentCommentId(0L);
        comment.setAnonymousCode(resolveCommentAlias(post, student.getId()));
        comment.setContentText(content);
        comment.setStatus(urgent ? 2 : 1);
        commentMapper.insert(comment);
        if (!urgent) {
            treeholePostMapper.changeCommentCount(post.getId(), TenantContextHolder.getRequiredTenantId(), 1);
        } else {
            createWarningIfAbsent(student.getId(), student.getSchoolId(), 4, comment.getId(), 3,
                    "树洞评论触发安全关怀规则（正文保持匿名隔离）");
        }
        return comment.getId();
    }

    @Transactional(rollbackFor = Exception.class)
    public void deleteComment(Long id) {
        EduStudentDO student = requireCurrentStudent();
        EduTreeholeCommentDO comment = id == null ? null : commentMapper.selectById(id);
        if (comment == null || !Objects.equals(comment.getSchoolId(), student.getSchoolId())
                || !Objects.equals(comment.getStudentId(), student.getId())) {
            throw exception(TREEHOLE_COMMENT_INVALID, "只能删除自己的评论");
        }
        commentMapper.deleteById(id);
        if (Objects.equals(comment.getStatus(), 1)) {
            treeholePostMapper.changeCommentCount(comment.getPostId(), TenantContextHolder.getRequiredTenantId(), -1);
        }
    }

    public EduTreeholeUploadRespVO uploadMedia(MultipartFile file) throws IOException {
        EduStudentDO student = requireCurrentStudent();
        if (file == null || file.isEmpty()) throw exception(TREEHOLE_MEDIA_INVALID, "文件不能为空");
        byte[] content = file.getBytes();
        String mimeType = FileTypeUtils.getMineType(content, file.getOriginalFilename());
        int mediaType = resolveMediaType(mimeType);
        validateSize(mediaType, content.length);
        FileService.FileUploadResult stored = fileService.createPrivateFileWithResult(content, file.getOriginalFilename(),
                "education/treehole/" + student.getSchoolId(), mimeType,
                SecurityFrameworkUtils.getLoginUserId(), TenantContextHolder.getRequiredTenantId());
        return new EduTreeholeUploadRespVO(stored.id(), mediaType, file.getOriginalFilename(), mimeType,
                (long) content.length);
    }

    public MediaContent getMediaContent(Long mediaId) throws Exception {
        EduStudentDO student = requireCurrentStudent();
        EduTreeholeMediaDO media = mediaId == null ? null : mediaMapper.selectById(mediaId);
        if (media == null || !Objects.equals(media.getSchoolId(), student.getSchoolId())) {
            throw exception(TREEHOLE_MEDIA_INVALID, "媒体不存在");
        }
        validateReadable(media.getPostId(), student);
        FileDO file = fileService.getFile(media.getFileId());
        byte[] content = fileService.getFileContent(file.getConfigId(), file.getPath());
        if (content == null) throw exception(TREEHOLE_MEDIA_INVALID, "媒体文件已失效");
        return new MediaContent(file.getName(), file.getType(), content);
    }

    private EduStudentDO requireCurrentStudent() {
        Long userId = SecurityFrameworkUtils.getLoginUserId();
        EduStudentDO student = userId == null ? null : studentMapper.selectByUserId(userId);
        if (student == null || !Objects.equals(student.getSchoolId(), managementService.getCurrentSchoolId())
                || !Objects.equals(student.getUserId(), userId)) {
            throw exception(TREEHOLE_STUDENT_REQUIRED);
        }
        return student;
    }

    private EduTreeholePostDO validateReadable(Long id, EduStudentDO student) {
        EduTreeholePostDO post = getPostInSchool(id, student.getSchoolId());
        if (Objects.equals(post.getStudentId(), student.getId())) return post;
        if (!Objects.equals(post.getShareMode(), 2) || !Objects.equals(post.getShareStatus(), 1)
                || !Objects.equals(post.getAuditStatus(), 1) || !Boolean.TRUE.equals(post.getVisibleFlag())) {
            throw exception(TREEHOLE_NOT_EXISTS);
        }
        return post;
    }

    private EduTreeholePostDO getPostInSchool(Long id, Long schoolId) {
        EduTreeholePostDO post = id == null ? null : treeholePostMapper.selectById(id);
        if (post == null || !Objects.equals(post.getSchoolId(), schoolId)) throw exception(TREEHOLE_NOT_EXISTS);
        return post;
    }

    private List<MediaFile> validateMediaFiles(List<Long> fileIds) {
        if (fileIds == null || fileIds.isEmpty()) return List.of();
        if (new HashSet<>(fileIds).size() != fileIds.size()) {
            throw exception(TREEHOLE_MEDIA_INVALID, "不能重复引用同一文件");
        }
        Long userId = SecurityFrameworkUtils.getLoginUserId();
        List<MediaFile> result = new java.util.ArrayList<>();
        int videoCount = 0;
        for (Long fileId : fileIds) {
            FileDO file;
            try {
                file = fileService.getFile(fileId);
            } catch (RuntimeException ex) {
                throw exception(TREEHOLE_MEDIA_INVALID, "文件不存在");
            }
            if (!Objects.equals(file.getCreator(), String.valueOf(userId))) {
                throw exception(TREEHOLE_MEDIA_INVALID, "只能使用当前账号上传的文件");
            }
            int mediaType = resolveMediaType(file.getType());
            validateSize(mediaType, file.getSize() == null ? 0 : file.getSize());
            if (mediaType == 2 && ++videoCount > 1) throw exception(TREEHOLE_MEDIA_INVALID, "每条树洞最多一个视频");
            result.add(new MediaFile(file, mediaType));
        }
        return result;
    }

    private void insertMedia(EduTreeholePostDO post, List<MediaFile> files) {
        for (int index = 0; index < files.size(); index++) {
            MediaFile file = files.get(index);
            EduTreeholeMediaDO media = new EduTreeholeMediaDO();
            media.setSchoolId(post.getSchoolId());
            media.setPostId(post.getId());
            media.setFileId(file.file().getId());
            media.setMediaType(file.mediaType());
            media.setSort(index + 1);
            mediaMapper.insert(media);
        }
    }

    private EduTreeholeRespVO toResp(EduTreeholePostDO source, EduStudentDO currentStudent) {
        EduTreeholeRespVO target = new EduTreeholeRespVO();
        target.setId(source.getId());
        target.setAnonymousCode(StrUtil.blankToDefault(source.getAnonymousCode(), "匿名同学"));
        target.setMine(Objects.equals(source.getStudentId(), currentStudent.getId()));
        target.setCategory(source.getCategory());
        target.setContent(source.getContentText());
        target.setShareMode(source.getShareMode());
        target.setVisible(source.getVisibleFlag());
        target.setAllowComment(source.getAllowComment());
        target.setCommentCount(source.getCommentCount());
        target.setPostedTime(source.getPostedTime());
        target.setMedia(mediaMapper.selectByPostId(source.getId()).stream().map(this::toMediaResp).toList());
        return target;
    }

    private EduTreeholeRespVO.Media toMediaResp(EduTreeholeMediaDO source) {
        EduTreeholeRespVO.Media target = new EduTreeholeRespVO.Media();
        target.setId(source.getId());
        target.setMediaType(source.getMediaType());
        FileDO file;
        try {
            file = fileService.getFile(source.getFileId());
        } catch (RuntimeException ignored) {
            return target;
        }
        target.setFileName(file.getName());
        target.setMimeType(file.getType());
        target.setSize(file.getSize());
        target.setAccessPath("/education/psychology/treehole/media/content?id=" + source.getId());
        return target;
    }

    private EduTreeholeCommentRespVO toCommentResp(EduTreeholeCommentDO source, EduTreeholePostDO post,
                                                    EduStudentDO currentStudent) {
        EduTreeholeCommentRespVO target = new EduTreeholeCommentRespVO();
        target.setId(source.getId());
        target.setAnonymousCode(source.getAnonymousCode());
        target.setMine(Objects.equals(source.getStudentId(), currentStudent.getId()));
        target.setPostAuthor(Objects.equals(source.getStudentId(), post.getStudentId()));
        target.setContent(source.getContentText());
        target.setCreateTime(source.getCreateTime());
        return target;
    }

    private String resolveCommentAlias(EduTreeholePostDO post, Long studentId) {
        if (Objects.equals(post.getStudentId(), studentId)) return post.getAnonymousCode();
        EduTreeholeCommentDO existing = commentMapper.selectLatestByStudent(post.getId(), studentId);
        return existing == null ? randomAlias("匿名同学") : existing.getAnonymousCode();
    }

    private int resolveMediaType(String mimeType) {
        String normalized = StrUtil.blankToDefault(mimeType, "").toLowerCase(Locale.ROOT);
        if (IMAGE_MIME_TYPES.contains(normalized)) return 1;
        if (VIDEO_MIME_TYPES.contains(normalized)) return 2;
        throw exception(TREEHOLE_MEDIA_INVALID, "仅支持 JPG/PNG/WebP/GIF/HEIC 图片或 MP4/WebM/MOV 视频");
    }

    private void validateSize(int mediaType, long size) {
        long max = mediaType == 1 ? IMAGE_MAX_BYTES : VIDEO_MAX_BYTES;
        if (size <= 0 || size > max) {
            throw exception(TREEHOLE_MEDIA_INVALID, mediaType == 1 ? "图片不能超过10MB" : "视频不能超过100MB");
        }
    }

    private boolean containsUrgentTerm(String content) {
        String normalized = content.replaceAll("\\s+", "");
        return URGENT_TERMS.stream().anyMatch(normalized::contains);
    }

    private String randomAlias(String prefix) {
        return prefix + "-" + IdUtil.fastSimpleUUID().substring(0, 4).toUpperCase(Locale.ROOT);
    }

    private void createWarningIfAbsent(Long studentId, Long schoolId, Integer sourceType, Long sourceId,
                                       Integer level, String reason) {
        if (warningMapper.selectBySource(sourceType, sourceId) != null) return;
        EduPsychWarningDO warning = new EduPsychWarningDO();
        warning.setTenantId(TenantContextHolder.getRequiredTenantId());
        warning.setSchoolId(schoolId);
        warning.setStudentId(studentId);
        warning.setSourceType(sourceType);
        warning.setSourceId(sourceId);
        warning.setWarningLevel(level);
        warning.setWarningReason(reason);
        warning.setWarningStatus(0);
        warning.setFollowUserId(0L);
        warningMapper.insert(warning);
    }

    private record MediaFile(FileDO file, int mediaType) {}
    public record MediaContent(String fileName, String mimeType, byte[] content) {}
}
