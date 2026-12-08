package cn.iocoder.yudao.module.education.framework.datapermission;

import cn.hutool.crypto.digest.DigestUtil;
import cn.iocoder.yudao.framework.common.enums.UserTypeEnum;
import cn.iocoder.yudao.framework.common.util.json.JsonUtils;
import cn.iocoder.yudao.framework.datapermission.core.aop.DataPermissionContextHolder;
import cn.iocoder.yudao.framework.datapermission.core.db.DataPermissionRuleHandler;
import cn.iocoder.yudao.framework.datapermission.core.rule.DataPermissionRuleFactoryImpl;
import cn.iocoder.yudao.framework.security.core.LoginUser;
import cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils;
import cn.iocoder.yudao.framework.tenant.config.TenantProperties;
import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import cn.iocoder.yudao.framework.tenant.core.db.TenantDatabaseInterceptor;
import cn.iocoder.yudao.module.education.dal.dataobject.*;
import cn.iocoder.yudao.module.education.dal.mysql.EduQuestionKnowledgeRelMapper;
import cn.iocoder.yudao.module.education.service.EduDataScopeService;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.MybatisSqlSessionFactoryBuilder;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.baomidou.mybatisplus.extension.plugins.MybatisPlusInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.DataPermissionInterceptor;
import com.baomidou.mybatisplus.extension.plugins.inner.TenantLineInnerInterceptor;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.apache.ibatis.datasource.unpooled.UnpooledDataSource;
import org.apache.ibatis.mapping.Environment;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.transaction.jdbc.JdbcTransactionFactory;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.mockito.MockedStatic;

import java.sql.DriverManager;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

/** Native MySQL JSON/hash and production tenant/SCORE plugins. Fixed loopback;
 * each test creates and retains its own synthetic schema, never the business DB.
 * Login and scope resolution remain mocks, not live-account authorization. */
@EnabledIfEnvironmentVariable(named = "EDU_KNOWLEDGE_STATS_MYSQL_TEST", matches = "1")
class EduKnowledgeStatsMysqlTest {
    private SqlSession session;
    private EduQuestionKnowledgeRelMapper mapper;
    private MockedStatic<SecurityFrameworkUtils> security;
    private LoginUser login;
    private EduDataScope scope;
    private final EduDataScopeService scopes = mock(EduDataScopeService.class);

    @BeforeEach
    void setup() throws Exception {
        String password = System.getenv("EDU_TEST_MYSQL_PASSWORD");
        if (password == null || password.isBlank()) throw new IllegalStateException("Explicit synthetic MySQL test credentials required");
        String options = "?useSSL=false&allowPublicKeyRetrieval=true&characterEncoding=UTF-8&connectTimeout=5000&socketTimeout=30000";
        String server = "jdbc:mysql://127.0.0.1:3306/";
        String schema = "edu_knowledge_stats_test_" + UUID.randomUUID().toString().replace("-", "");
        try (var connection = DriverManager.getConnection(server + options, "root", password)) {
            if (!connection.getMetaData().getDatabaseProductName().equals("MySQL")
                    || connection.getMetaData().getDatabaseMajorVersion() < 8) throw new IllegalStateException("MySQL 8+ required");
            try (var sql = connection.createStatement()) {
                sql.execute("CREATE DATABASE `" + schema + "` CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci");
            }
            System.out.printf("KNOWLEDGE_STATS_MYSQL_FIXTURE schema=%s version=%s retained=true%n", schema,
                    connection.getMetaData().getDatabaseProductVersion());
        }
        var ds = new UnpooledDataSource("com.mysql.cj.jdbc.Driver", server + schema + options, "root", password);
        try (var connection = ds.getConnection(); var sql = connection.createStatement()) {
            for (String table : List.of("edu_campus", "edu_subject")) {
                sql.execute("CREATE TABLE " + table + "(id BIGINT PRIMARY KEY,tenant_id BIGINT,school_id BIGINT,status INT,deleted BOOLEAN)");
            }
            sql.execute("CREATE TABLE edu_grade(id BIGINT PRIMARY KEY,tenant_id BIGINT,school_id BIGINT,campus_id BIGINT,status INT,deleted BOOLEAN)");
            sql.execute("CREATE TABLE edu_class(id BIGINT PRIMARY KEY,tenant_id BIGINT,school_id BIGINT,campus_id BIGINT,grade_id BIGINT,status INT,deleted BOOLEAN)");
            sql.execute("CREATE TABLE edu_school_year(id BIGINT PRIMARY KEY,tenant_id BIGINT,school_id BIGINT,start_date DATE,end_date DATE,status INT,deleted BOOLEAN)");
            sql.execute("CREATE TABLE edu_semester(id BIGINT PRIMARY KEY,tenant_id BIGINT,school_id BIGINT,school_year_id BIGINT,semester_no INT,start_date DATE,end_date DATE,status INT,deleted BOOLEAN)");
            sql.execute("CREATE TABLE edu_exam(id BIGINT PRIMARY KEY,tenant_id BIGINT,school_id BIGINT,semester_id BIGINT,grade_id BIGINT,class_id BIGINT,subject_id BIGINT,start_date DATE,end_date DATE,deleted BOOLEAN)");
            sql.execute("CREATE TABLE edu_exam_subject(id BIGINT PRIMARY KEY,tenant_id BIGINT,school_id BIGINT,exam_id BIGINT,subject_id BIGINT,full_score DECIMAL(10,2),deleted BOOLEAN)");
            sql.execute("CREATE TABLE edu_exam_score(id BIGINT PRIMARY KEY,tenant_id BIGINT,school_id BIGINT,exam_id BIGINT,exam_subject_id BIGINT,student_id BIGINT,subject_id BIGINT,grade_id BIGINT,class_id BIGINT,final_score DECIMAL(10,2),absent_flag BOOLEAN,deleted BOOLEAN)");
            sql.execute("CREATE TABLE edu_exam_question_record(id BIGINT PRIMARY KEY,tenant_id BIGINT,school_id BIGINT,exam_id BIGINT,exam_subject_id BIGINT,student_id BIGINT,subject_id BIGINT,grade_id BIGINT,class_id BIGINT,question_id BIGINT,paper_question_id BIGINT,record_revision BIGINT,review_status INT,graded_time DATETIME,student_score DECIMAL(10,2),full_score DECIMAL(10,2),deleted BOOLEAN)");
            sql.execute("CREATE TABLE edu_exam_paper(id BIGINT PRIMARY KEY,tenant_id BIGINT,school_id BIGINT,exam_id BIGINT,exam_subject_id BIGINT,subject_id BIGINT,grade_id BIGINT,deleted BOOLEAN)");
            sql.execute("CREATE TABLE edu_exam_paper_question(id BIGINT PRIMARY KEY,tenant_id BIGINT,school_id BIGINT,paper_id BIGINT,question_id BIGINT,score DECIMAL(10,2),snapshot_version INT,snapshot_captured_at DATETIME,snapshot_hash VARCHAR(64),question_snapshot_json LONGTEXT,deleted BOOLEAN)");
            // This catalog relation intentionally has no deleted column, matching its production DO.
            sql.execute("CREATE TABLE edu_question_knowledge_rel(id BIGINT PRIMARY KEY,tenant_id BIGINT,school_id BIGINT,question_id BIGINT,knowledge_point_id BIGINT,weight DECIMAL(10,2),is_primary BOOLEAN)");
            sql.execute("INSERT INTO edu_campus VALUES(50,1,7,0,0)");
            sql.execute("INSERT INTO edu_subject VALUES(60,1,7,0,0),(61,1,7,0,0)");
            sql.execute("INSERT INTO edu_grade VALUES(40,1,7,50,0,0)");
            sql.execute("INSERT INTO edu_class VALUES(30,1,7,50,40,0,0),(31,1,7,50,40,0,0)");
            sql.execute("INSERT INTO edu_school_year VALUES(10,1,7,'2026-08-01','2027-07-31',0,0)");
            sql.execute("INSERT INTO edu_semester VALUES(101,1,7,10,1,'2026-09-01','2027-01-31',0,0),(102,1,7,10,2,'2027-02-01','2027-06-30',0,0)");
            sql.execute("INSERT INTO edu_exam VALUES(1,1,7,101,40,30,60,'2026-10-01','2026-10-01',0),"
                    + "(2,1,7,102,40,30,60,'2027-03-01','2027-03-01',0),(3,1,7,101,40,31,60,'2026-10-01','2026-10-01',0),"
                    + "(4,1,7,101,40,30,61,'2026-10-01','2026-10-01',0),(5,1,7,102,40,31,61,'2027-03-01','2027-03-01',0),"
                    + "(6,1,7,101,40,31,61,'2026-10-01','2026-10-01',0),(7,1,7,102,40,30,61,'2027-03-01','2027-03-01',0),"
                    + "(9,2,7,101,40,30,60,'2026-10-01','2026-10-01',0)");
            sql.execute("INSERT INTO edu_exam_subject SELECT id*100,tenant_id,school_id,id,subject_id,100,0 FROM edu_exam");
        }
        TenantContextHolder.setTenantId(1L); TenantContextHolder.setIgnore(false); DataPermissionContextHolder.clear();
        security = mockStatic(SecurityFrameworkUtils.class, CALLS_REAL_METHODS);
        security.when(SecurityFrameworkUtils::getLoginUser).thenAnswer(ignored -> login);
        when(scopes.resolve(99L)).thenAnswer(ignored -> scope);
        useScope(new EduDataScope().setUserId(99L).setTenantId(1L).setSchoolId(7L));
        scope.getTeachingExamGrants().add(grant(101,30,60));
        var config = new MybatisConfiguration(); config.setMapUnderscoreToCamelCase(true);
        config.setLogImpl(org.apache.ibatis.logging.stdout.StdOutImpl.class);
        config.setEnvironment(new Environment("knowledge-stats", new JdbcTransactionFactory(), ds));
        var assistant = new MapperBuilderAssistant(config,"knowledge-fixture");
        for (var type : List.of(EduCampusDO.class,EduSubjectDO.class,EduGradeDO.class,EduClassDO.class,
                EduAcademicYearDO.class,EduSemesterDO.class,EduExamDO.class,EduExamSubjectDO.class,
                EduExamScoreDO.class,EduExamQuestionRecordDO.class,EduQuestionKnowledgeRelDO.class)) TableInfoHelper.initTableInfo(assistant,type);
        var plugins = new MybatisPlusInterceptor();
        plugins.addInnerInterceptor(new DataPermissionInterceptor(new DataPermissionRuleHandler(new DataPermissionRuleFactoryImpl(List.of(new EduDataPermissionRule(scopes))))));
        plugins.addInnerInterceptor(new TenantLineInnerInterceptor(new TenantDatabaseInterceptor(new TenantProperties())));
        config.addInterceptor(plugins);config.addMapper(EduQuestionKnowledgeRelMapper.class);
        session = new MybatisSqlSessionFactoryBuilder().build(config).openSession();
        mapper = session.getMapper(EduQuestionKnowledgeRelMapper.class);
    }

    private void useScope(EduDataScope value) {
        scope=value;login=new LoginUser();login.setId(99L);login.setTenantId(1L);login.setUserType(UserTypeEnum.ADMIN.getValue());
        sessionClear();
    }
    private void sessionClear() { if (session != null) session.clearCache(); }
    private EduDataScope.TeachingExamGrant grant(long term,long clazz,long subject) {
        return new EduDataScope.TeachingExamGrant(1L,7L,term,50L,40L,clazz,subject);
    }
    private void execute(String sql,Object...args) throws Exception {
        try(var statement=session.getConnection().prepareStatement(sql)) {
            for(int i=0;i<args.length;i++)statement.setObject(i+1,args[i]);statement.execute();
        }
        sessionClear();
    }
    private void evidence(long id,long exam,int score) throws Exception {
        long paper=id+1000, question=id+2000;
        long subject=exam==4||exam==5||exam==6||exam==7?61:60;
        long clazz=exam==3||exam==5||exam==6?31:30;
        long tenant=exam==9?2:1;
        String snapshot=JsonUtils.toJsonString(Map.of("version",1,"paperId",paper,"schoolId",7,"questionId",600,
                "subjectId",subject,"gradeId",40,"questionType",6,"stem","冻结原题",
                "knowledgePoints",List.of(Map.of("id",12),Map.of("id","13"))));
        execute("INSERT INTO edu_exam_paper VALUES(?,?,7,?,?,?,40,0)",paper,tenant,exam,exam*100,subject);
        execute("INSERT INTO edu_exam_paper_question VALUES(?,?,7,?,600,10,1,NOW(),?,?,0)",question,tenant,paper,DigestUtil.sha256Hex(snapshot),snapshot);
        execute("INSERT INTO edu_exam_question_record VALUES(?,?,7,?,?,501,?,40,?,600,?,0,1,NOW(),?,10,0)",id,tenant,exam,exam*100,subject,clazz,question,score);
        execute("INSERT INTO edu_exam_score VALUES(?,?,7,?,?,501,?,40,?,100,0,0)",id,tenant,exam,exam*100,subject,clazz);
    }

    @AfterEach
    void cleanup() {
        try { if(session!=null){session.commit(true);session.close();} }
        finally {if(security!=null)security.close();TenantContextHolder.clear();DataPermissionContextHolder.clear();}
    }

    @Test void nativeJsonBatchMatchesSinglePointQueriesAndPreservesZeroAndUnknownSamples() throws Exception {
        evidence(1,1,10); evidence(2,1,0);
        for(long exam:List.of(2L,3L,4L,9L))evidence(exam+10,exam,2);
        evidence(90,1,2); execute("UPDATE edu_exam_paper_question SET snapshot_hash=REPEAT('0',64) WHERE id=2090");
        evidence(91,1,2); execute("UPDATE edu_exam_paper_question SET question_snapshot_json='broken',snapshot_hash=SHA2('broken',256) WHERE id=2091");
        evidence(92,1,2); execute("UPDATE edu_exam_question_record SET review_status=0 WHERE id=92");
        evidence(93,1,2); execute("UPDATE edu_exam_question_record SET student_score=11 WHERE id=93");
        assertThat(mapper.selectAnswerCountByKnowledgePointId(12L)).isEqualTo(2);
        var rows=mapper.selectSnapshotStatsByKnowledgePointIds(List.of(12L,13L,999L));
        assertThat(rows).hasSize(2);
        for(var row:rows){
            assertThat(row.getAnswerCount()).isEqualTo(2);
            assertThat(row.getWrongCount()).isEqualTo(1);
            assertThat(row.getAccuracyRate()).isEqualByComparingTo("50.00");
            assertThat(mapper.selectAnswerCountByKnowledgePointId(row.getKnowledgePointId())).isEqualTo(row.getAnswerCount());
            assertThat(mapper.selectWrongCountByKnowledgePointId(row.getKnowledgePointId())).isEqualTo(row.getWrongCount());
            assertThat(mapper.selectAccuracyRateByKnowledgePointId(row.getKnowledgePointId())).isEqualByComparingTo(row.getAccuracyRate());
        }
        assertThat(mapper.selectSnapshotStatsByKnowledgePointIds(List.of())).isEmpty();
        execute("INSERT INTO edu_question_knowledge_rel VALUES(1,1,7,600,12,1,1),(2,1,7,601,12,1,1),(3,2,7,600,12,1,1)");
        assertThat(mapper.selectQuestionCountsByKnowledgePointIds(List.of(12L,999L))).singleElement()
                .satisfies(row->assertThat(row.getQuestionCount()).isEqualTo(2));
    }

    @Test void exactTeachingTuplesAndRevocationRemainEnforcedInGroupedQuery() throws Exception {
        scope.getTeachingExamGrants().add(grant(102,31,61));
        for(long exam:List.of(1L,2L,3L,4L,5L,6L,7L))evidence(exam,exam,2);
        assertThat(mapper.selectSnapshotStatsByKnowledgePointIds(List.of(12L))).singleElement()
                .satisfies(row->assertThat(row.getAnswerCount()).isEqualTo(2));
        execute("UPDATE edu_semester SET status=1 WHERE id=101");
        assertThat(mapper.selectSnapshotStatsByKnowledgePointIds(List.of(12L))).singleElement()
                .satisfies(row->assertThat(row.getAnswerCount()).isEqualTo(1));
        useScope(new EduDataScope().setTenantId(1L).setSchoolId(7L).setUserId(99L));
        assertThat(mapper.selectSnapshotStatsByKnowledgePointIds(List.of(12L))).isEmpty();
    }
}
