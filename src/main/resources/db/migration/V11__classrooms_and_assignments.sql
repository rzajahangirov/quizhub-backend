CREATE TABLE classrooms (
    id uuid PRIMARY KEY,
    owner_id uuid NOT NULL REFERENCES users (id) ON DELETE RESTRICT,
    name varchar(100) NOT NULL,
    description varchar(1000) NOT NULL DEFAULT '',
    invite_code varchar(12) UNIQUE NOT NULL,
    status varchar(10) NOT NULL DEFAULT 'ACTIVE' CHECK (status IN ('ACTIVE','ARCHIVED')),
    join_policy varchar(10) NOT NULL DEFAULT 'OPEN' CHECK (join_policy IN ('OPEN','APPROVAL'))
);
CREATE INDEX idx_classrooms_owner ON classrooms (owner_id, id);

CREATE TABLE classroom_members (
    classroom_id uuid NOT NULL REFERENCES classrooms (id) ON DELETE RESTRICT,
    student_id uuid NOT NULL REFERENCES student_profiles (user_id) ON DELETE RESTRICT,
    status varchar(10) NOT NULL CHECK (status IN ('PENDING','ACTIVE','LEFT','REMOVED')),
    PRIMARY KEY (classroom_id, student_id)
);
CREATE INDEX idx_classroom_members_student ON classroom_members (student_id, classroom_id);

CREATE TABLE assignments (
    id uuid PRIMARY KEY,
    classroom_id uuid NOT NULL REFERENCES classrooms (id) ON DELETE RESTRICT,
    quiz_version_id uuid NOT NULL REFERENCES quiz_versions (id) ON DELETE RESTRICT,
    title varchar(100) NOT NULL,
    instructions varchar(2000) NOT NULL DEFAULT '',
    status varchar(10) NOT NULL DEFAULT 'DRAFT' CHECK (status IN ('DRAFT','PUBLISHED','CLOSED','ARCHIVED')),
    open_at timestamptz,
    due_at timestamptz,
    late_until timestamptz,
    attempts_allowed integer NOT NULL DEFAULT 1 CHECK (attempts_allowed BETWEEN 1 AND 100),
    grade_policy varchar(6) NOT NULL DEFAULT 'BEST' CHECK (grade_policy IN ('BEST','LATEST')),
    CHECK (open_at IS NULL OR due_at IS NULL OR open_at < due_at),
    CHECK (late_until IS NULL OR (due_at IS NOT NULL AND due_at < late_until))
);
CREATE INDEX idx_assignments_classroom ON assignments (classroom_id, id);

CREATE TABLE assignment_recipients (
    assignment_id uuid NOT NULL REFERENCES assignments (id) ON DELETE RESTRICT,
    student_id uuid NOT NULL REFERENCES student_profiles (user_id) ON DELETE RESTRICT,
    excused boolean NOT NULL DEFAULT false,
    PRIMARY KEY (assignment_id, student_id)
);
CREATE INDEX idx_assignment_recipients_student ON assignment_recipients (student_id, assignment_id);
ALTER TABLE attempts ADD COLUMN assignment_id uuid;
ALTER TABLE attempts ADD CONSTRAINT fk_attempts_assignment_recipient FOREIGN KEY (assignment_id, student_id)
    REFERENCES assignment_recipients (assignment_id, student_id) ON DELETE RESTRICT;
ALTER TABLE attempts ADD CONSTRAINT ck_attempts_assignment_student CHECK (assignment_id IS NULL OR student_id IS NOT NULL);
CREATE INDEX idx_attempts_assignment_student ON attempts (assignment_id, student_id, finished_at) WHERE assignment_id IS NOT NULL;
CREATE UNIQUE INDEX uq_assignment_active_attempt ON attempts (assignment_id, student_id)
    WHERE assignment_id IS NOT NULL AND status = 'IN_PROGRESS';
