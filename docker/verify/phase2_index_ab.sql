-- Run in psql. Synthetic tables are private to the current session.
BEGIN;
CREATE TEMP TABLE ab_course (LIKE public.course INCLUDING ALL);
CREATE TEMP TABLE ab_section (LIKE public.section INCLUDING ALL);
INSERT INTO ab_course SELECT 'C'||i, 'Course '||i, 3, '' FROM generate_series(1,1000) i;
INSERT INTO ab_section(course_code,term,lecturer,capacity,session)
SELECT 'C'||(1+i%1000), '2026-1','Lecturer '||i,100,1 FROM generate_series(1,5000) i;
ANALYZE ab_section;
ANALYZE ab_course;
PREPARE by_code AS SELECT s.*, c.name, c.credits,c.prerequisite
FROM ab_section s JOIN ab_course c ON c.code=s.course_code
WHERE s.course_code='C742' ORDER BY s.id LIMIT 20;
EXECUTE by_code;
EXPLAIN (ANALYZE,BUFFERS) EXECUTE by_code;
EXPLAIN (ANALYZE,BUFFERS) EXECUTE by_code;
EXPLAIN (ANALYZE,BUFFERS) EXECUTE by_code;
CREATE INDEX ab_code_id ON ab_section(course_code,id);
EXECUTE by_code;
EXPLAIN (ANALYZE,BUFFERS) EXECUTE by_code;
EXPLAIN (ANALYZE,BUFFERS) EXECUTE by_code;
EXPLAIN (ANALYZE,BUFFERS) EXECUTE by_code;
SELECT pg_size_pretty(pg_relation_size('ab_code_id')) AS index_size;
DEALLOCATE by_code;
ROLLBACK;
