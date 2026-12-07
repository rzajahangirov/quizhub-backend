package com.quizapp.backend.config;

import com.quizapp.backend.enums.AttemptStatus;
import com.quizapp.backend.enums.QuizStatus;
import com.quizapp.backend.enums.UserRole;
import com.quizapp.backend.enums.VersionStatus;
import org.hibernate.dialect.PostgreSQLDialect;
import org.hibernate.engine.jdbc.dialect.spi.DialectResolutionInfo;

import java.util.Arrays;
import java.util.Map;

public class QuizHubPostgreSqlDialect extends PostgreSQLDialect {

    private static final Map<String, EnumType> ENUM_TYPES = Map.of(
            UserRole.class.getSimpleName(), new EnumType("user_role", UserRole.class),
            QuizStatus.class.getSimpleName(), new EnumType("quiz_status", QuizStatus.class),
            VersionStatus.class.getSimpleName(), new EnumType("version_status", VersionStatus.class),
            AttemptStatus.class.getSimpleName(), new EnumType("attempt_status", AttemptStatus.class)
    );

    public QuizHubPostgreSqlDialect() {
        super();
    }

    public QuizHubPostgreSqlDialect(DialectResolutionInfo info) {
        super(info);
    }

    @Override
    public String getEnumTypeDeclaration(String name, String[] values) {
        EnumType type = ENUM_TYPES.get(name);
        return super.getEnumTypeDeclaration(type == null ? name : type.sqlName(), values);
    }

    @Override
    public String[] getCreateEnumTypeCommand(String name, String[] values) {
        EnumType type = ENUM_TYPES.get(name);
        if (type == null) {
            return super.getCreateEnumTypeCommand(name, values);
        }

        String[] declaredValues = Arrays.stream(type.javaType().getEnumConstants())
                .map(Enum::name)
                .toArray(String[]::new);
        String createType = super.getCreateEnumTypeCommand(type.sqlName(), declaredValues)[0];
        return new String[]{"do $quizhub$ begin " + createType
                + "; exception when duplicate_object then null; end; $quizhub$"};
    }

    @Override
    public String[] getDropEnumTypeCommand(String name) {
        // Schema update must keep existing enum types and the columns that depend on them.
        return ENUM_TYPES.containsKey(name) ? new String[0] : super.getDropEnumTypeCommand(name);
    }

    private record EnumType(String sqlName, Class<? extends Enum<?>> javaType) {
    }
}
