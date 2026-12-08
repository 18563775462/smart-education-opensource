package cn.iocoder.yudao.module.education.service;

import cn.iocoder.yudao.module.education.dal.dataobject.EduTeachingAssignmentDO;
import cn.iocoder.yudao.module.education.dal.mysql.EduTeachingAssignmentMapper;
import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.MybatisSqlSessionFactoryBuilder;
import org.apache.ibatis.datasource.unpooled.UnpooledDataSource;
import org.apache.ibatis.mapping.Environment;
import org.apache.ibatis.session.SqlSession;
import org.apache.ibatis.transaction.jdbc.JdbcTransactionFactory;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Actual MyBatis insert/update/select; not an HTTP ACL or MySQL DDL acceptance test. */
class EduTeachingAssignmentPersistenceTest {

    private SqlSession database() throws Exception {
        var ds = new UnpooledDataSource("org.h2.Driver", "jdbc:h2:mem:" + UUID.randomUUID()
                + ";MODE=MySQL;DB_CLOSE_DELAY=-1", "sa", "");
        try (var connection = ds.getConnection(); var statement = connection.createStatement()) {
            statement.execute("""
                    CREATE TABLE edu_class_teacher_rel (
                      id BIGINT PRIMARY KEY, tenant_id BIGINT NOT NULL, school_id BIGINT NOT NULL,
                      semester_id BIGINT NULL, class_id BIGINT, teacher_id BIGINT, subject_id BIGINT,
                      role_type INT, main_flag BOOLEAN, start_date DATE, end_date DATE,
                      status INT, remark VARCHAR(1000), creator VARCHAR(64), updater VARCHAR(64),
                      create_time TIMESTAMP, update_time TIMESTAMP, deleted BOOLEAN DEFAULT FALSE,
                      CONSTRAINT uk_teacher_class_subject_term UNIQUE
                        (tenant_id,school_id,class_id,teacher_id,subject_id,role_type,semester_id,deleted)
                    )
                    """);
        }
        var configuration = new MybatisConfiguration();
        configuration.setEnvironment(new Environment("test", new JdbcTransactionFactory(), ds));
        configuration.addMapper(EduTeachingAssignmentMapper.class);
        return new MybatisSqlSessionFactoryBuilder().build(configuration).openSession();
    }

    @Test
    void semesterIdSurvivesRealInsertReloadAndUpdateWhileDerivedPairDoesNotPersist() throws Exception {
        try (var session = database()) {
            var mapper = session.getMapper(EduTeachingAssignmentMapper.class);
            mapper.insert(row(1L, 101L).setAcademicYearId(10L).setSemester(1));
            session.clearCache();
            var loaded = mapper.selectById(1L);
            assertThat(loaded.getSemesterId()).isEqualTo(101L);
            assertThat(loaded.getAcademicYearId()).isNull();
            assertThat(loaded.getSemester()).isNull();
            mapper.updateById(loaded.setSemesterId(102L));
            session.clearCache();
            assertThat(mapper.selectById(1L).getSemesterId()).isEqualTo(102L);
        }
    }

    @Test
    void sameTeachingTupleCanCoexistAcrossTermsButDuplicateWithinTermCannot() throws Exception {
        try (var session = database()) {
            var mapper = session.getMapper(EduTeachingAssignmentMapper.class);
            mapper.insert(row(1L, 101L));
            mapper.insert(row(2L, 102L));
            assertThat(mapper.selectById(1L).getSemesterId()).isEqualTo(101L);
            assertThat(mapper.selectById(2L).getSemesterId()).isEqualTo(102L);
            assertThatThrownBy(() -> mapper.insert(row(3L, 101L))).isInstanceOf(RuntimeException.class);
        }
    }

    @Test
    void legacyNullBindingRemainsNullAndLogicalDeletionStillApplies() throws Exception {
        try (var session = database()) {
            var mapper = session.getMapper(EduTeachingAssignmentMapper.class);
            mapper.insert(row(1L, null));
            assertThat(mapper.selectById(1L).getSemesterId()).isNull();
            mapper.deleteById(1L);
            assertThat(mapper.selectById(1L)).isNull();
            try (var statement = session.getConnection().createStatement();
                 var rows = statement.executeQuery("SELECT semester_id,deleted FROM edu_class_teacher_rel WHERE id=1")) {
                assertThat(rows.next()).isTrue();
                assertThat(rows.getObject(1)).isNull();
                assertThat(rows.getBoolean(2)).isTrue();
            }
        }
    }

    private EduTeachingAssignmentDO row(Long id, Long term) {
        var row = new EduTeachingAssignmentDO().setId(id).setSchoolId(7L).setSemesterId(term)
                .setClassId(30L).setTeacherId(70L).setSubjectId(60L).setRoleType(1).setMainFlag(false)
                .setStartDate(LocalDate.of(2026, 9, 1)).setEndDate(LocalDate.of(2027, 1, 15)).setStatus(0);
        row.setTenantId(1L);
        row.setDeleted(false);
        return row;
    }
}
