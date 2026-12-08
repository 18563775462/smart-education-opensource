package cn.iocoder.yudao.module.education.service;

import cn.iocoder.yudao.module.education.controller.admin.vo.EduExamPaperBlueprintReqVO;
import cn.iocoder.yudao.module.education.controller.admin.vo.EduExamPaperBlueprintRespVO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduExamDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduExamSubjectDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduKnowledgePointDO;
import cn.iocoder.yudao.module.education.dal.dataobject.EduQuestionDO;
import cn.iocoder.yudao.module.education.dal.mysql.EduExamSubjectMapper;
import cn.iocoder.yudao.module.education.dal.mysql.EduKnowledgePointMapper;
import jakarta.annotation.Resource;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static cn.iocoder.yudao.framework.common.exception.util.ServiceExceptionUtil.exception;
import static cn.iocoder.yudao.module.education.enums.ErrorCodeConstants.*;

/** 出卷蓝图预览：按题型、题数、分值和难度从授权题库自动选题，只返回候选结果，不直接写试卷。 */
@Service
public class EduExamPaperBlueprintService {

    private static final int CANDIDATE_LIMIT = 2000;
    private static final int EASY = 1;
    private static final int MEDIUM = 2;
    private static final int HARD = 3;

    @Resource private EduExamSubjectMapper examSubjectMapper;
    @Resource private EduKnowledgePointMapper knowledgePointMapper;
    @Resource private EduManagementService managementService;
    @Resource private EduQuestionBankService questionBankService;
    @Resource private EduExamQuestionSnapshotService questionSnapshotService;

    public EduExamPaperBlueprintRespVO preview(EduExamPaperBlueprintReqVO reqVO) {
        EduExamDO exam = managementService.getExam(reqVO.getExamId());
        EduExamSubjectDO examSubject = examSubjectMapper.selectByExamAndSubject(exam.getId(), exam.getSubjectId());
        if (examSubject == null) throw exception(SUBJECT_NOT_EXISTS);

        validateSections(reqVO.getSections());
        Map<Long, String> pointNames = validateKnowledgePoints(reqVO.getSections(), exam);
        BigDecimal plannedTotalScore = reqVO.getSections().stream()
                .map(section -> section.getScore().multiply(BigDecimal.valueOf(section.getCount())))
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        List<EduQuestionDO> candidates = questionBankService.listGeneratableQuestions(
                exam.getSubjectId(), exam.getGradeId(), reqVO.getBankIds(), CANDIDATE_LIMIT);
        boolean truncated = candidates.size() > CANDIDATE_LIMIT;
        if (truncated) candidates = new ArrayList<>(candidates.subList(0, CANDIDATE_LIMIT));
        List<EduQuestionDO> pool = candidates;

        List<String> warnings = new ArrayList<>();
        if (truncated) {
            warnings.add("可选题库题目超过 " + CANDIDATE_LIMIT + " 条，本次仅使用前 "
                    + CANDIDATE_LIMIT + " 条；如需更精确覆盖请缩小来源题库范围");
        }
        if (pool.isEmpty()) {
            warnings.add("当前学科和年级没有可用的已启用且审核通过题目，请先维护题库或完成题目审核");
        }

        Random random = reqVO.getRandomSeed() == null ? new Random() : new Random(reqVO.getRandomSeed());
        List<EduQuestionDO> selectedQuestions = new ArrayList<>();
        List<EduExamPaperBlueprintRespVO.QuestionItem> questions = new ArrayList<>();
        List<EduExamPaperBlueprintRespVO.SectionResult> sectionResults = new ArrayList<>();
        int questionNo = 0;
        BigDecimal totalScore = BigDecimal.ZERO;

        List<List<EduQuestionDO>> allocations = allocate(reqVO.getSections(), pool, random);
        for (int index = 0; index < reqVO.getSections().size(); index++) {
            EduExamPaperBlueprintReqVO.Section section = reqVO.getSections().get(index);
            PickOutcome outcome = summarize(section, allocations.get(index));
            selectedQuestions.addAll(outcome.selected());

            for (EduQuestionDO question : outcome.selected()) {
                questionNo++;
                EduExamPaperBlueprintRespVO.QuestionItem item = new EduExamPaperBlueprintRespVO.QuestionItem();
                item.setQuestionId(question.getId());
                item.setQuestionNo(String.valueOf(questionNo));
                item.setSectionName(section.getSectionName().trim());
                item.setQuestionType(question.getQuestionType());
                item.setDifficultyLevel(question.getDifficultyLevel());
                item.setScore(section.getScore());
                item.setSort(questionNo);
                item.setStem(question.getStem());
                item.setOptionsJson(question.getOptionsJson());
                item.setAnswer(question.getAnswer());
                item.setAnalysis(question.getAnalysis());
                item.setKnowledgePointIds(question.getKnowledgePointIds());
                item.setKnowledgePointNames(question.getKnowledgePointNames());
                item.setBankName(question.getBankName());
                questions.add(item);
                totalScore = totalScore.add(section.getScore());
            }

            EduExamPaperBlueprintRespVO.SectionResult result = new EduExamPaperBlueprintRespVO.SectionResult();
            result.setSectionName(section.getSectionName().trim());
            result.setQuestionType(section.getQuestionType());
            result.setRequestedCount(section.getCount());
            result.setSelectedCount(outcome.selected().size());
            result.setRequestedEasyCount(outcome.hasDifficultyTarget() ? outcome.easyTarget() : null);
            result.setRequestedMediumCount(outcome.hasDifficultyTarget() ? outcome.mediumTarget() : null);
            result.setRequestedHardCount(outcome.hasDifficultyTarget() ? outcome.hardTarget() : null);
            result.setSelectedEasyCount(outcome.selectedEasy());
            result.setSelectedMediumCount(outcome.selectedMedium());
            result.setSelectedHardCount(outcome.selectedHard());
            result.setFallbackUsed(outcome.fallbackUsed());
            result.setKnowledgeCoverage(sectionCoverage(section, pointNames, outcome.selected(), warnings));
            sectionResults.add(result);

            appendSectionWarnings(section, outcome, warnings);
        }

        boolean countMatched = sectionResults.stream()
                .allMatch(section -> section.getRequestedCount().equals(section.getSelectedCount()));
        boolean scoreMatched = totalScore.compareTo(examSubject.getFullScore()) == 0;
        if (plannedTotalScore.compareTo(examSubject.getFullScore()) != 0) {
            warnings.add("蓝图计划总分 " + plannedTotalScore.stripTrailingZeros().toPlainString()
                    + " 与考试满分 " + examSubject.getFullScore().stripTrailingZeros().toPlainString()
                    + " 不一致，请调整蓝图题数或每题分值");
        }
        if (!scoreMatched) {
            warnings.add("自动选题总分 " + totalScore.stripTrailingZeros().toPlainString()
                    + "，与考试满分 " + examSubject.getFullScore().stripTrailingZeros().toPlainString()
                    + " 不一致，请调整蓝图题数或每题分值后再保存");
        }

        EduExamPaperBlueprintRespVO response = new EduExamPaperBlueprintRespVO();
        response.setQuestions(questions);
        if (countMatched && scoreMatched) {
            Map<Long, String> fingerprints = questionSnapshotService.fingerprints(selectedQuestions);
            questions.forEach(item -> item.setContentFingerprint(fingerprints.get(item.getQuestionId())));
        }
        response.setTotalScore(totalScore);
        response.setPlannedTotalScore(plannedTotalScore);
        response.setExamFullScore(examSubject.getFullScore());
        response.setScoreMatched(scoreMatched);
        response.setCountMatched(countMatched);
        response.setEasyCount((int) questions.stream()
                .filter(item -> Objects.equals(item.getDifficultyLevel(), EASY)).count());
        response.setMediumCount((int) questions.stream()
                .filter(item -> Objects.equals(item.getDifficultyLevel(), MEDIUM)).count());
        response.setHardCount((int) questions.stream()
                .filter(item -> Objects.equals(item.getDifficultyLevel(), HARD)).count());
        response.setSections(sectionResults);
        response.setKnowledgeCoverage(buildKnowledgeCoverage(pointNames, questions, warnings));
        response.setWarnings(warnings);
        response.setCandidateTruncated(truncated);
        return response;
    }

    private void validateSections(List<EduExamPaperBlueprintReqVO.Section> sections) {
        Set<String> names = new HashSet<>();
        for (EduExamPaperBlueprintReqVO.Section section : sections) {
            if (!names.add(section.getSectionName().trim())) {
                throw exception(EXAM_PAPER_INVALID, "大题名称不能重复：" + section.getSectionName().trim());
            }
            boolean hasDifficultyTarget = section.getEasyCount() != null
                    || section.getMediumCount() != null || section.getHardCount() != null;
            if (!hasDifficultyTarget) continue;
            int easy = section.getEasyCount() == null ? 0 : section.getEasyCount();
            int medium = section.getMediumCount() == null ? 0 : section.getMediumCount();
            int hard = section.getHardCount() == null ? 0 : section.getHardCount();
            if (easy + medium + hard != section.getCount()) {
                throw exception(EXAM_PAPER_INVALID,
                        "「" + section.getSectionName().trim() + "」易/中/难数量之和必须等于题数");
            }
        }
    }

    private Map<Long, String> validateKnowledgePoints(List<EduExamPaperBlueprintReqVO.Section> sections, EduExamDO exam) {
        Set<Long> pointIds = sections.stream()
                .filter(section -> section.getKnowledgePointIds() != null)
                .flatMap(section -> section.getKnowledgePointIds().stream())
                .filter(Objects::nonNull)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        if (pointIds.isEmpty()) return Collections.emptyMap();
        Map<Long, EduKnowledgePointDO> points = knowledgePointMapper.selectBatchIds(pointIds).stream()
                .collect(Collectors.toMap(EduKnowledgePointDO::getId, item -> item));
        Map<Long, String> names = new LinkedHashMap<>();
        for (Long pointId : pointIds) {
            EduKnowledgePointDO point = points.get(pointId);
            if (point == null) throw exception(EXAM_PAPER_INVALID, "知识点不存在或无权访问：" + pointId);
            if (!Objects.equals(point.getSchoolId(), exam.getSchoolId())
                    || !Objects.equals(point.getSubjectId(), exam.getSubjectId())
                    || !Objects.equals(point.getGradeId(), exam.getGradeId())) {
                throw exception(EXAM_PAPER_INVALID,
                        "知识点「" + point.getName() + "」与考试的学科或年级不一致");
            }
            names.put(pointId, point.getName());
        }
        return names;
    }

    private List<List<EduQuestionDO>> allocate(List<EduExamPaperBlueprintReqVO.Section> sections,
            List<EduQuestionDO> pool, Random random) {
        List<List<EduQuestionDO>> eligible = new ArrayList<>();
        List<List<EduQuestionDO>> allocations = new ArrayList<>();
        for (var section : sections) {
            eligible.add(pool.stream().filter(question -> eligibleForSection(section, question))
                    .collect(Collectors.toCollection(ArrayList::new)));
            allocations.add(new ArrayList<>());
        }
        var order = IntStream.range(0, sections.size()).boxed()
                .sorted(Comparator.comparingInt(index -> eligible.get(index).size())).toList();
        Map<Long, Integer> owners = new HashMap<>();
        for (int index : order) {
            List<EduQuestionDO> available = eligible.get(index).stream()
                    .filter(question -> !owners.containsKey(question.getId())).toList();
            List<EduQuestionDO> selected = pickForSection(sections.get(index), available, random);
            allocations.set(index, selected);
            selected.forEach(question -> owners.put(question.getId(), index));
            Collections.shuffle(eligible.get(index), random);
        }
        for (int index : order) {
            while (allocations.get(index).size() < sections.get(index).getCount()) {
                if (!fillGap(index, eligible, allocations, owners, new HashSet<>())) break;
            }
        }
        return allocations;
    }

    /** 找到可用的替代链，避免前面的大题占用后面大题唯一能用的题目。 */
    private boolean fillGap(int index, List<List<EduQuestionDO>> eligible,
            List<List<EduQuestionDO>> allocations, Map<Long, Integer> owners, Set<Integer> visited) {
        if (!visited.add(index)) return false;
        for (EduQuestionDO question : eligible.get(index)) {
            Integer owner = owners.get(question.getId());
            if (owner != null && !fillGap(owner, eligible, allocations, owners, visited)) continue;
            if (owner != null) allocations.get(owner).remove(question);
            allocations.get(index).add(question);
            owners.put(question.getId(), index);
            return true;
        }
        return false;
    }

    static boolean eligibleForSection(EduExamPaperBlueprintReqVO.Section section, EduQuestionDO question) {
        return Objects.equals(question.getQuestionType(), section.getQuestionType())
                && (section.getKnowledgePointIds() == null || section.getKnowledgePointIds().isEmpty()
                || question.getKnowledgePointIds() != null
                && section.getKnowledgePointIds().stream().anyMatch(question.getKnowledgePointIds()::contains));
    }

    private List<EduQuestionDO> pickForSection(EduExamPaperBlueprintReqVO.Section section,
            List<EduQuestionDO> available, Random random) {
        Set<Long> points = section.getKnowledgePointIds() == null
                ? Collections.emptySet() : new LinkedHashSet<>(section.getKnowledgePointIds());
        List<EduQuestionDO> selected = new ArrayList<>();
        Set<Long> selectedIds = new HashSet<>();
        fillByDifficulty(available, selected, selectedIds, points, random, EASY, orZero(section.getEasyCount()), section.getCount());
        fillByDifficulty(available, selected, selectedIds, points, random, MEDIUM, orZero(section.getMediumCount()), section.getCount());
        fillByDifficulty(available, selected, selectedIds, points, random, HARD, orZero(section.getHardCount()), section.getCount());
        // 允许同一知识点范围内用其他难度补足。
        fill(available, section.getCount(), points, random, selected, selectedIds);
        return selected;
    }

    private PickOutcome summarize(EduExamPaperBlueprintReqVO.Section section, List<EduQuestionDO> selected) {
        boolean hasDifficultyTarget = section.getEasyCount() != null
                || section.getMediumCount() != null || section.getHardCount() != null;
        int easyTarget = orZero(section.getEasyCount());
        int mediumTarget = orZero(section.getMediumCount());
        int hardTarget = orZero(section.getHardCount());
        int selectedEasy = countDifficulty(selected, EASY);
        int selectedMedium = countDifficulty(selected, MEDIUM);
        int selectedHard = countDifficulty(selected, HARD);
        boolean fallbackUsed = hasDifficultyTarget
                && (selectedEasy < easyTarget || selectedMedium < mediumTarget || selectedHard < hardTarget);
        return new PickOutcome(selected, hasDifficultyTarget, easyTarget, mediumTarget, hardTarget,
                selectedEasy, selectedMedium, selectedHard, fallbackUsed);
    }

    private int orZero(Integer count) { return count == null ? 0 : count; }

    private void fillByDifficulty(List<EduQuestionDO> available, List<EduQuestionDO> selected,
            Set<Long> selectedIds, Set<Long> points, Random random,
            int difficulty, int target, int sectionCount) {
        if (target <= 0) return;
        List<EduQuestionDO> bucket = available.stream()
                .filter(question -> Objects.equals(question.getDifficultyLevel(), difficulty))
                .collect(Collectors.toCollection(ArrayList::new));
        fill(bucket, Math.min(sectionCount, selected.size() + target), points, random, selected, selectedIds);
    }

    private void fill(List<EduQuestionDO> candidates, int targetCount, Set<Long> points,
            Random random, List<EduQuestionDO> selected, Set<Long> selectedIds) {
        List<EduQuestionDO> available = candidates.stream()
                .filter(question -> !selectedIds.contains(question.getId())).toList();
        if (available.isEmpty() || selected.size() >= targetCount) return;

        if (points.isEmpty()) {
            List<EduQuestionDO> shuffled = new ArrayList<>(available);
            Collections.shuffle(shuffled, random);
            for (EduQuestionDO question : shuffled) {
                if (selected.size() >= targetCount) break;
                if (selectedIds.add(question.getId())) selected.add(question);
            }
            return;
        }

        // 先按知识点轮转，尽量让每个指定知识点都覆盖到题目。
        Map<Long, List<EduQuestionDO>> byPoint = new LinkedHashMap<>();
        for (Long pointId : points) {
            List<EduQuestionDO> matches = available.stream()
                    .filter(question -> question.getKnowledgePointIds() != null
                            && question.getKnowledgePointIds().contains(pointId))
                    .collect(Collectors.toCollection(ArrayList::new));
            Collections.shuffle(matches, random);
            byPoint.put(pointId, matches);
        }
        boolean progressed = true;
        while (selected.size() < targetCount && progressed) {
            progressed = false;
            for (List<EduQuestionDO> matches : byPoint.values()) {
                if (selected.size() >= targetCount) break;
                for (EduQuestionDO question : matches) {
                    if (!selectedIds.contains(question.getId())) {
                        selectedIds.add(question.getId());
                        selected.add(question);
                        progressed = true;
                        break;
                    }
                }
            }
        }
    }

    private int countDifficulty(List<EduQuestionDO> questions, int difficulty) {
        return (int) questions.stream()
                .filter(question -> Objects.equals(question.getDifficultyLevel(), difficulty)).count();
    }

    private void appendSectionWarnings(EduExamPaperBlueprintReqVO.Section section, PickOutcome outcome,
            List<String> warnings) {
        String name = section.getSectionName().trim();
        int requested = section.getCount();
        int selectedCount = outcome.selected().size();
        boolean difficultyShortage = outcome.hasDifficultyTarget()
                && (outcome.selectedEasy() < outcome.easyTarget()
                || outcome.selectedMedium() < outcome.mediumTarget()
                || outcome.selectedHard() < outcome.hardTarget());
        if (difficultyShortage) {
            warnings.add("「" + name + "」难度题量不足：需要易/中/难 "
                    + outcome.easyTarget() + "/" + outcome.mediumTarget() + "/" + outcome.hardTarget()
                    + " 题，实际 " + outcome.selectedEasy() + "/" + outcome.selectedMedium()
                    + "/" + outcome.selectedHard() + " 题，"
                    + (selectedCount >= requested ? "已用其他难度补足" : "且总题量未补足"));
        }
        if (selectedCount < requested) {
            boolean restricted = section.getKnowledgePointIds() != null && !section.getKnowledgePointIds().isEmpty();
            warnings.add("「" + name + "」需要 " + requested + " 题，当前符合条件的可用题目只有 "
                    + selectedCount + " 题（缺 " + (requested - selectedCount) + " 题），"
                    + (restricted ? "未选用指定知识点以外的题目；请补充题库或经教师确认后调整范围、题数"
                                  : "请补充题库或调整题数"));
        }
    }

    private List<EduExamPaperBlueprintRespVO.KnowledgeCoverage> buildKnowledgeCoverage(
            Map<Long, String> pointNames, List<EduExamPaperBlueprintRespVO.QuestionItem> questions,
            List<String> warnings) {
        if (pointNames.isEmpty()) return Collections.emptyList();
        List<EduExamPaperBlueprintRespVO.KnowledgeCoverage> result = new ArrayList<>();
        for (Map.Entry<Long, String> entry : pointNames.entrySet()) {
            int matched = (int) questions.stream()
                    .filter(item -> item.getKnowledgePointIds() != null
                            && item.getKnowledgePointIds().contains(entry.getKey()))
                    .count();
            result.add(coverage(entry.getKey(), entry.getValue(), matched));
            if (matched == 0) {
                warnings.add("知识点「" + entry.getValue() + "」在本次自动选题中没有匹配题目");
            }
        }
        return result;
    }

    private List<EduExamPaperBlueprintRespVO.KnowledgeCoverage> sectionCoverage(
            EduExamPaperBlueprintReqVO.Section section, Map<Long, String> pointNames,
            List<EduQuestionDO> questions, List<String> warnings) {
        if (section.getKnowledgePointIds() == null) return List.of();
        return section.getKnowledgePointIds().stream().distinct().map(pointId -> {
            int matched = (int) questions.stream()
                    .filter(question -> question.getKnowledgePointIds() != null
                            && question.getKnowledgePointIds().contains(pointId))
                    .count();
            String name = pointNames.get(pointId);
            if (matched == 0) {
                warnings.add("「" + section.getSectionName().trim() + "」未覆盖知识点「" + name + "」");
            }
            return coverage(pointId, name, matched);
        }).toList();
    }

    private EduExamPaperBlueprintRespVO.KnowledgeCoverage coverage(Long pointId, String name, int matched) {
        return new EduExamPaperBlueprintRespVO.KnowledgeCoverage()
                .setKnowledgePointId(pointId).setKnowledgePointName(name).setMatchedCount(matched);
    }

    private record PickOutcome(List<EduQuestionDO> selected, boolean hasDifficultyTarget,
                               int easyTarget, int mediumTarget, int hardTarget,
                               int selectedEasy, int selectedMedium, int selectedHard, boolean fallbackUsed) { }
}
