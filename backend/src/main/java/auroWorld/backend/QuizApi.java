package auroWorld.backend;

import com.google.gson.Gson;
import io.javalin.Javalin;
import io.javalin.http.Context;
import io.javalin.http.UploadedFile;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.sql.*;
import java.time.Instant;
import java.time.Duration;
import java.util.*;

public final class QuizApi {
    private final Database db;
    private final Authenticator authenticator;
    private static final Gson JSON = new Gson();
    private static final int FILE_LIMIT = 10 * 1024 * 1024;
    private static final HttpClient HTTP = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
    static final String AUTH_URL = System.getenv().getOrDefault("SUPABASE_URL", "https://buwpfzsnbdxdurrdwaao.supabase.co");
    static final String AUTH_KEY = System.getenv().getOrDefault("SUPABASE_ANON_KEY", "eyJhbGciOiJIUzI1NiIsInR5cCI6IkpXVCJ9.eyJpc3MiOiJzdXBhYmFzZSIsInJlZiI6ImJ1d3BmenNuYmR4ZHVycmR3YWFvIiwicm9sZSI6ImFub24iLCJpYXQiOjE3OTI1NDIyODMsImV4cCI6MjEwODExODI4M30.HaWF-pNXtWGuN5zAjqznFTuKxXk8a5C06k5FhcTSpuA");
    private static final Map<String, String> TYPES = Map.ofEntries(
        Map.entry("pdf", "application/pdf"), Map.entry("png", "image/png"),
        Map.entry("jpg", "image/jpeg"), Map.entry("jpeg", "image/jpeg"), Map.entry("webp", "image/webp"),
        Map.entry("txt", "text/plain"), Map.entry("csv", "text/csv"),
        Map.entry("doc", "application/msword"), Map.entry("docx", "application/vnd.openxmlformats-officedocument.wordprocessingml.document"),
        Map.entry("ppt", "application/vnd.ms-powerpoint"), Map.entry("pptx", "application/vnd.openxmlformats-officedocument.presentationml.presentation"),
        Map.entry("xls", "application/vnd.ms-excel"), Map.entry("xlsx", "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet")
    );

    public QuizApi(Database db) { this.db = db; this.authenticator = this::authenticate; }
    QuizApi(Database db, Authenticator authenticator) { this.db = db; this.authenticator = authenticator; }

    private Connection connection() throws SQLException {
        var conn = db.getConnection();
        conn.unwrap(org.postgresql.PGConnection.class).setPrepareThreshold(0);
        return conn;
    }

    public void register(Javalin app) throws Exception {
        try (var stream = QuizApi.class.getResourceAsStream("/quiz-schema.sql"); var conn = connection()) {
            if (stream == null) throw new IllegalStateException("Missing quiz schema");
            conn.setAutoCommit(false);
            try (var statement = conn.createStatement()) {
                for (String sql : new String(stream.readAllBytes(), StandardCharsets.UTF_8).split(";")) {
                    if (!sql.isBlank()) statement.execute(sql);
                }
                conn.commit();
            } catch (Exception e) { conn.rollback(); throw e; }
        }
        try (var stream = QuizApi.class.getResourceAsStream("/course-schedule-schema.sql"); var conn = connection()) {
            conn.setAutoCommit(false);
            try (var statement = conn.createStatement()) {
                for (String sql : new String(stream.readAllBytes(), StandardCharsets.UTF_8).replace("\uFEFF", "").split(";")) if (!sql.isBlank()) statement.execute(sql);
                conn.commit();
            } catch (Exception e) { conn.rollback(); throw e; }
        }
        new CourseScheduleApi(this).register(app);
        new LiveEventApi(this).register(app);
        new CourseMaterialGuards(this).register(app);
        app.get("/quiz-api/admin/accounts", ctx -> handle(ctx, (conn, user) -> {
            require("admin".equals(user.role), 403, "Administrator access required.");
            return rows(conn, "SELECT username,email,role, unique_id FROM users ORDER BY lower(username)");
        }));
        app.post("/quiz-api/account/setup", this::setupAccount);
        app.get("/quiz-api/account", ctx -> handle(ctx, (conn, user) -> {
            var profiles = rows(conn, "SELECT u.firstname,u.lastname,u.username,u.email,u.role,p.birthday,p.note FROM users u LEFT JOIN profile_attributes p ON p.uuid::text=u.unique_id::text WHERE u.unique_id::text=?", user.id);
            require(!profiles.isEmpty(), 404, "Account profile not found.");
            return profiles.get(0);
        }));
        app.get("/quiz-api/units/{unitId}", ctx -> handle(ctx, (conn, user) -> {
            var unit = unit(conn, id(ctx, "unitId"));
            boolean manager = manage(user, unit);
            require(manager || enrolled(conn, user, unit), 403, "Enroll in this course to view quizzes.");
            require(ctx.queryParam("lessonId") == null || ctx.queryParam("lessonId").matches("[1-9][0-9]{0,8}"), 400, "Invalid lesson ID.");
            Long lessonId = ctx.queryParam("lessonId") == null ? null : Long.valueOf(ctx.queryParam("lessonId"));
            if (lessonId != null) require(!rows(conn, "SELECT lesson_id FROM unit_lessons WHERE lesson_id=? AND unit_id=?", lessonId, unit.get("unit_id")).isEmpty(), 404, "Lesson not found in this unit.");
            var quizzes = lessonId == null
                ? rows(conn, "SELECT q.* FROM course_quizzes q WHERE unit_id=? AND (published OR ?) ORDER BY id", unit.get("unit_id"), manager)
                : rows(conn, "SELECT q.* FROM course_quizzes q WHERE unit_id=? AND lesson_id=? AND (published OR ?) ORDER BY id", unit.get("unit_id"), lessonId, manager);
            for (var quiz : quizzes) {
                quiz.remove("instructions");
                quiz.remove("questions_json");
                quiz.put("status", status(quiz, Instant.now()));
                quiz.put("submitted", !rows(conn, "SELECT id FROM quiz_submissions WHERE quiz_id=? AND user_id=? AND submitted_at IS NOT NULL LIMIT 1", quiz.get("id"), user.id).isEmpty());
            }
            return Map.of("quizzes", quizzes, "can_manage", manager);
        }));
        app.get("/quiz-api/lessons/{lessonId}/live-links", ctx -> handle(ctx, (conn, user) -> {
            var lesson = one(conn, "SELECT unit_id FROM unit_lessons WHERE lesson_id=?", id(ctx, "lessonId"));
            var parent = unit(conn, ((Number) lesson.get("unit_id")).longValue());
            require(manage(user, parent) || enrolled(conn, user, parent), 403, "Enroll to view live links.");
            return rows(conn, "SELECT * FROM lesson_live_links WHERE lesson_id=? ORDER BY id", id(ctx, "lessonId"));
        }));
        app.post("/quiz-api/lessons/{lessonId}/live-links", ctx -> handle(ctx, (conn, user) -> {
            var lesson = one(conn, "SELECT unit_id FROM unit_lessons WHERE lesson_id=?", id(ctx, "lessonId"));
            require(manage(user, unit(conn, ((Number) lesson.get("unit_id")).longValue())), 403, "Only the course instructor can add live links.");
            var form = JSON.fromJson(ctx.body(), LiveLinkForm.class);
            require(form != null && form.title != null && !form.title.isBlank() && form.title.length() <= 200 && form.url != null && form.url.length() <= 2048, 400, "Enter a title and valid link.");
            var uri = URI.create(form.url.trim());
            require(("https".equalsIgnoreCase(uri.getScheme()) || "http".equalsIgnoreCase(uri.getScheme())) && uri.getHost() != null && uri.getUserInfo() == null, 400, "Use an HTTP or HTTPS link.");
            return one(conn, "INSERT INTO lesson_live_links(lesson_id,title,url) VALUES (?,?,?) RETURNING *", id(ctx, "lessonId"), form.title.trim(), uri.toString());
        }));
        app.get("/quiz-api/units/{unitId}/resources", ctx -> handle(ctx, (conn, user) -> {
            var unit = unit(conn, id(ctx, "unitId"));
            boolean manager = manage(user, unit);
            require(manager || enrolled(conn, user, unit), 403, "Enroll in this course to view resources.");
            return Map.of("can_manage", manager, "resources", rows(conn, "SELECT * FROM unit_resources WHERE unit_id=? ORDER BY id", unit.get("unit_id")));
        }));
        app.post("/quiz-api/units/{unitId}/resources", ctx -> handle(ctx, (conn, user) -> saveResource(ctx, conn, user, true)));
        app.put("/quiz-api/resources/{resourceId}", ctx -> handle(ctx, (conn, user) -> saveResource(ctx, conn, user, false)));
        app.delete("/quiz-api/resources/{resourceId}", ctx -> handle(ctx, (conn, user) -> {
            var resource = one(conn, "SELECT * FROM unit_resources WHERE id=?", id(ctx, "resourceId"));
            require(manage(user, unit(conn, ((Number) resource.get("unit_id")).longValue())), 403, "Only the course instructor or an administrator can delete resources.");
            update(conn, "DELETE FROM unit_resources WHERE id=?", resource.get("id"));
            return Map.of("deleted", true);
        }));
        app.get("/quiz-api/calendar-courses", ctx -> handle(ctx, (conn, user) -> rows(conn,
            "SELECT " + ("instructor".equals(user.role) ? "true" : "false") + " AS \"calendarOwner\", c.course_id AS \"courseId\", c.title, c.instructor, c.times, c.start_date AS \"startDate\", c.thumbnail, c.live_url AS \"liveUrl\", c.days_of_week AS \"daysOfWeek\" FROM courses c WHERE " +
            "(" + ("instructor".equals(user.role) ? "c.instructor=?" : calendarCourseScope(user)) + ") AND NOT EXISTS(SELECT 1 FROM course_offerings o WHERE o.course_id=c.course_id AND o.teacher=c.instructor) ORDER BY c.course_id", "instructor".equals(user.role) ? user.username : user.id)));
        app.get("/quiz-api/calendar", ctx -> handle(ctx, (conn, user) -> rows(conn,
            "SELECT q.id, q.title, q.due_at, q.late_until, q.release_at, c.course_id, c.title AS course_title, u.title AS unit_title, " +
            "EXISTS(SELECT 1 FROM quiz_submissions s WHERE s.quiz_id=q.id AND s.user_id=? AND s.submitted_at IS NOT NULL) AS submitted " +
            "FROM course_quizzes q JOIN course_units u ON u.unit_id=q.unit_id JOIN courses c ON c.course_id=u.course_id " +
            (!"user".equals(user.role) ? "WHERE q.due_at IS NOT NULL AND " : "WHERE q.published AND q.due_at IS NOT NULL AND ") + calendarCourseScope(user) + " ORDER BY q.due_at", user.id, "instructor".equals(user.role) ? user.username : user.id)));
        app.get("/quiz-api/quizzes/{quizId}", ctx -> handle(ctx, (conn, user) -> {
            var quiz = quiz(conn, id(ctx, "quizId"), false);
            boolean manager = manage(user, quiz) && !("admin".equals(user.role) && "student".equals(ctx.queryParam("view")));
            quiz.put("is_admin", "admin".equals(user.role));
            require("admin".equals(user.role) || manager || (bool(quiz, "published") && enrolled(conn, user, quiz)), 403, "This quiz is not available to you.");
            Instant now = Instant.now();
            boolean released = bool(quiz, "published") && time(quiz, "release_at") != null && !now.isBefore(time(quiz, "release_at"));
            String questionsJson = (String) quiz.remove("questions_json");
            var questions = OnlineQuiz.read(questionsJson);
            quiz.put("questions", manager ? questions : released && "online".equals(quiz.get("mode")) ? OnlineQuiz.publicQuestions(questions) : List.of());
            quiz.put("mode_locked", !rows(conn, "SELECT id FROM quiz_submissions WHERE quiz_id=? LIMIT 1", quiz.get("id")).isEmpty());
            quiz.put("questions_locked", !rows(conn, "SELECT id FROM quiz_submissions WHERE quiz_id=? AND submitted_at IS NOT NULL LIMIT 1", quiz.get("id")).isEmpty());
            quiz.put("can_manage", manager);
            if (manager) quiz.put("lessons", rows(conn, "SELECT lesson_id,lesson_title FROM unit_lessons WHERE unit_id=? ORDER BY sort_order,lesson_id", quiz.get("unit_id")));
            int used = attemptsUsed(conn, quiz.get("id"), user.id);
            quiz.put("attempts_used", used);
            quiz.put("attempts_remaining", Math.max(0, ((Number) quiz.get("max_attempts")).intValue() - used));
            quiz.put("can_submit", !manager && canSubmit(quiz, now) && used < ((Number) quiz.get("max_attempts")).intValue());
            quiz.put("status", status(quiz, now));
            quiz.put("server_now", now.toString());
            quiz.put("files", manager || (released && !"online".equals(quiz.get("mode"))) ? files(conn, quiz.get("id"), null) : List.of());
            if (!manager && !released) quiz.remove("instructions");
            var submissions = rows(conn, "SELECT s.*, COALESCE(u.username, s.user_id) AS username FROM quiz_submissions s LEFT JOIN users u ON u.unique_id::text=s.user_id " +
                "WHERE s.quiz_id=? AND " + (manager ? "s.submitted_at IS NOT NULL" : "s.user_id=?") + " ORDER BY s.id DESC",
                manager ? new Object[]{quiz.get("id")} : new Object[]{quiz.get("id"), user.id});
            for (var submission : submissions) {
                submission.put("files", files(conn, quiz.get("id"), submission.get("id")));
                submission.put("feedback_files", files(conn, quiz.get("id"), submission.get("id"), true));
                Object answers = submission.remove("online_answers"), result = submission.remove("online_result");
                if (answers != null) submission.put("answers", com.google.gson.JsonParser.parseString((String) answers));
                if (result != null && submission.get("submitted_at") != null) submission.put("result", com.google.gson.JsonParser.parseString((String) result));
            }
            quiz.put("submissions", submissions);
            return quiz;
        }));
        app.post("/quiz-api/units/{unitId}", ctx -> handle(ctx, (conn, user) -> saveQuiz(ctx, conn, user, true)));
        app.put("/quiz-api/quizzes/{quizId}", ctx -> handle(ctx, (conn, user) -> saveQuiz(ctx, conn, user, false)));
        app.post("/quiz-api/quizzes/{quizId}/answers", ctx -> handle(ctx, (conn, user) -> saveAnswer(ctx, conn, user)));
        app.post("/quiz-api/quizzes/{quizId}/online-answers", ctx -> handle(ctx, (conn, user) -> saveOnlineAnswer(ctx, conn, user)));
        app.delete("/quiz-api/quizzes/{quizId}", ctx -> handle(ctx, (conn, user) -> {
            conn.setAutoCommit(false);
            var quiz = quiz(conn, id(ctx, "quizId"), true);
            require(manage(user, quiz), 403, "Only the course instructor or an administrator can delete quizzes.");
            update(conn, "DELETE FROM course_quizzes WHERE id=?", quiz.get("id"));
            conn.commit();
            return Map.of("deleted", true);
        }));
        app.put("/quiz-api/quizzes/{quizId}/submissions/{submissionId}/grade", ctx -> handle(ctx, (conn, user) -> {
            conn.setAutoCommit(false);
            var quiz = quiz(conn, id(ctx, "quizId"), true);
            require(manage(user, quiz), 403, "Only the course instructor or an administrator can grade answers.");
            require(!"online".equals(quiz.get("mode")), 400, "Online quizzes are graded automatically.");
            long submissionId = id(ctx, "submissionId");
            var submission = one(conn, "SELECT submitted_at FROM quiz_submissions WHERE id=? AND quiz_id=?", submissionId, quiz.get("id"));
            require(submission.get("submitted_at") != null, 400, "Draft answers cannot be graded.");
            var form = JSON.fromJson(ctx.formParam("metadata"), GradeForm.class);
            require(form != null && form.score != null && Double.isFinite(form.score) && form.score >= 0 && form.score <= 100, 400, "Enter a score between 0 and 100.");
            require(form.feedback == null || form.feedback.length() <= 20000, 400, "Feedback is too long.");
            replaceFiles(ctx, conn, ((Number) quiz.get("id")).longValue(), submissionId, form.keep_file_ids, true);
            update(conn, "UPDATE quiz_submissions SET score=?,feedback=?,graded_at=?,graded_by=? WHERE id=?",
                form.score, form.feedback == null ? "" : form.feedback, Instant.now(), user.id, submissionId);
            conn.commit();
            return Map.of("graded", true);
        }));
        app.get("/quiz-api/files/{fileId}", ctx -> handle(ctx, (conn, user) -> {
            var file = one(conn, "SELECT id,quiz_id,submission_id,filename,media_type FROM quiz_files WHERE id=?", id(ctx, "fileId"));
            var quiz = quiz(conn, ((Number) file.get("quiz_id")).longValue(), false);
            boolean manager = manage(user, quiz) && !("admin".equals(user.role) && "student".equals(ctx.queryParam("view")));
            quiz.put("is_admin", "admin".equals(user.role));
            if (file.get("submission_id") == null) {
                require(manager || (!"online".equals(quiz.get("mode")) && enrolled(conn, user, quiz) && bool(quiz, "published") && time(quiz, "release_at") != null && !Instant.now().isBefore(time(quiz, "release_at"))), 403, "Quiz files are not available yet.");
            } else {
                var answer = one(conn, "SELECT user_id,submitted_at FROM quiz_submissions WHERE id=?", file.get("submission_id"));
                require((manager && answer.get("submitted_at") != null) || (user.id.equals(answer.get("user_id")) && ("admin".equals(user.role) || enrolled(conn, user, quiz))), 403, "You cannot access this answer.");
            }
            try (var ps = prepare(conn, "SELECT content FROM quiz_files WHERE id=?", file.get("id")); var rs = ps.executeQuery()) {
                rs.next();
                ctx.header("Cache-Control", "no-store").header("X-Content-Type-Options", "nosniff");
                ctx.header("Content-Disposition", "attachment; filename*=UTF-8''" + URLEncoder.encode((String) file.get("filename"), StandardCharsets.UTF_8).replace("+", "%20"));
                ctx.contentType((String) file.get("media_type")).result(rs.getBytes(1));
            }
            return null;
        }));
    }

    private Object saveResource(Context ctx, Connection conn, User user, boolean create) throws Exception {
        var resource = create ? null : one(conn, "SELECT * FROM unit_resources WHERE id=?", id(ctx, "resourceId"));
        var unit = unit(conn, create ? id(ctx, "unitId") : ((Number) resource.get("unit_id")).longValue());
        require(manage(user, unit), 403, "Only the course instructor or an administrator can edit resources.");
        var form = JSON.fromJson(ctx.body(), ResourceForm.class);
        require(form != null && form.title != null && !form.title.isBlank() && form.title.length() <= 200, 400, "Enter a resource title (up to 200 characters).");
        require(form.description == null || form.description.length() <= 5000, 400, "Description is too long.");
        require(form.url != null && form.url.trim().length() <= 4000, 400, "Enter a valid web link.");
        String url = form.url.trim();
        URI parsed = URI.create(url);
        require(("https".equalsIgnoreCase(parsed.getScheme()) || "http".equalsIgnoreCase(parsed.getScheme())) && parsed.getHost() != null && parsed.getUserInfo() == null, 400, "Use a full http:// or https:// link without embedded login details.");
        String description = form.description == null ? "" : form.description.trim();
        if (create) return one(conn, "INSERT INTO unit_resources(unit_id,title,url,description) VALUES (?,?,?,?) RETURNING id", unit.get("unit_id"), form.title.trim(), url, description);
        update(conn, "UPDATE unit_resources SET title=?,url=?,description=? WHERE id=?", form.title.trim(), url, description, resource.get("id"));
        return Map.of("id", resource.get("id"));
    }

    private Object saveQuiz(Context ctx, Connection conn, User user, boolean create) throws Exception {
        conn.setAutoCommit(false);
        var target = create ? unit(conn, id(ctx, "unitId")) : quiz(conn, id(ctx, "quizId"), true);
        require(manage(user, target), 403, "Only the course instructor or an administrator can edit quizzes.");
        var body = JSON.fromJson(ctx.formParam("metadata"), QuizForm.class);
        require(body != null && body.title != null && !body.title.isBlank() && body.title.length() <= 200, 400, "Enter a title (up to 200 characters).");
        require(body.instructions == null || body.instructions.length() <= 20000, 400, "Instructions are too long.");
        Long lessonId = body.lesson_id != null ? body.lesson_id : !create && target.get("lesson_id") != null ? ((Number) target.get("lesson_id")).longValue() : null;
        require(lessonId != null, 400, "Choose a lesson for this quiz.");
        require(!rows(conn, "SELECT lesson_id FROM unit_lessons WHERE lesson_id=? AND unit_id=? FOR KEY SHARE", lessonId, target.get("unit_id")).isEmpty(), 400, "Choose a lesson in this unit.");
        int maxAttempts = body.max_attempts == null ? create ? 1 : ((Number) target.get("max_attempts")).intValue() : body.max_attempts;
        require(maxAttempts >= 1 && maxAttempts <= 20, 400, "Choose between 1 and 20 attempts.");
        String mode = body.mode == null ? create ? "file" : (String) target.get("mode") : body.mode;
        require("file".equals(mode) || "online".equals(mode), 400, "Choose file upload or online questions.");
        var questions = "online".equals(mode) ? body.questions == null && !create ? OnlineQuiz.read((String) target.get("questions_json")) : body.questions : List.<OnlineQuiz.Question>of();
        if ("online".equals(mode)) OnlineQuiz.validate(questions, body.published, ((Number) target.get("course_id")).longValue());
        String questionsJson = JSON.toJson(questions);
        boolean changed = !create && (!mode.equals(target.get("mode")) || !questionsJson.equals(target.get("questions_json")));
        if (!create && !mode.equals(target.get("mode"))) require(rows(conn, "SELECT id FROM quiz_submissions WHERE quiz_id=? LIMIT 1", target.get("id")).isEmpty(), 409, "The quiz type cannot change after a student has saved or submitted an answer.");
        if (changed) require(rows(conn, "SELECT id FROM quiz_submissions WHERE quiz_id=? AND submitted_at IS NOT NULL LIMIT 1", target.get("id")).isEmpty(), 409, "Questions cannot change after a student has submitted. Create another quiz instead.");
        Instant release = parseTime(body.release_at), due = parseTime(body.due_at), late = parseTime(body.late_until);
        // A missing release date means the quiz is released at the time it is saved.
        if (release == null) release = Instant.now();
        validateSchedule(body.published, release, due, late);
        if (!create && bool(target, "published")) {
            require(body.published, 400, "A published quiz cannot be moved back to draft.");
        }
        long quizId;
        if (create) {
            quizId = ((Number) one(conn, "INSERT INTO course_quizzes(unit_id,title,instructions,published,release_at,due_at,late_until) VALUES (?,?,?,?,?,?,?) RETURNING id",
                target.get("unit_id"), body.title.trim(), body.instructions == null ? "" : body.instructions, body.published, release, due, late).get("id")).longValue();
        } else {
            quizId = ((Number) target.get("id")).longValue();
            update(conn, "UPDATE course_quizzes SET title=?,instructions=?,published=?,release_at=?,due_at=?,late_until=?,updated_at=now() WHERE id=?",
                body.title.trim(), body.instructions == null ? "" : body.instructions, body.published, release, due, late, quizId);
        }
        update(conn, "UPDATE course_quizzes SET mode=?,questions_json=?,question_version=question_version+? WHERE id=?", mode, questionsJson, changed ? 1 : 0, quizId);
        update(conn, "UPDATE course_quizzes SET max_attempts=?,lesson_id=? WHERE id=?", maxAttempts, lessonId, quizId);
        if (body.after_video_id != null) {
            Long afterVideo = body.after_video_id == 0 ? null : body.after_video_id;
            require(afterVideo == null || !rows(conn, "SELECT video_id FROM unit_videos WHERE video_id=? AND lesson_id=?", afterVideo, lessonId).isEmpty(), 400, "Choose a video from this lesson.");
            update(conn, "UPDATE course_quizzes SET after_video_id=? WHERE id=?", afterVideo, quizId);
        }
        if ("file".equals(mode)) {
            replaceFiles(ctx, conn, quizId, null, body.keep_file_ids);
            require(!body.published || !files(conn, quizId, null).isEmpty(), 400, "Upload at least one question file before publishing.");
        }
        conn.commit();
        return Map.of("id", quizId);
    }

    private Object saveAnswer(Context ctx, Connection conn, User user) throws Exception {
        conn.setAutoCommit(false);
        var quiz = quiz(conn, id(ctx, "quizId"), true);
        require(!"online".equals(quiz.get("mode")), 400, "Use the online question form for this quiz.");
        require(("admin".equals(user.role) || (!manage(user, quiz) && enrolled(conn, user, quiz))), 403, "Only enrolled students can submit answers.");
        require(canSubmit(quiz, Instant.now()), 403, "The submission window is closed or has not opened.");
        requireAttempt(conn, quiz, user);
        var form = JSON.fromJson(ctx.formParam("metadata"), AnswerForm.class);
        require(form != null, 400, "Missing submission details.");
        long quizId = ((Number) quiz.get("id")).longValue();
        var drafts = rows(conn, "SELECT id FROM quiz_submissions WHERE quiz_id=? AND user_id=? AND submitted_at IS NULL", quizId, user.id);
        long submissionId = ((Number) (drafts.isEmpty()
            ? one(conn, "INSERT INTO quiz_submissions(quiz_id,user_id) VALUES (?,?) RETURNING id", quizId, user.id)
            : drafts.get(0)).get("id")).longValue();
        replaceFiles(ctx, conn, quizId, submissionId, form.keep_file_ids);
        require(!files(conn, quizId, submissionId).isEmpty(), 400, "Upload at least one answer file.");
        Instant now = Instant.now();
        require(canSubmit(quiz, now), 403, "The submission window closed while uploading. Your submission was not accepted.");
        if (form.submit) update(conn, "UPDATE quiz_submissions SET submitted_at=?,late=? WHERE id=?", now, isLate(quiz, now), submissionId);
        conn.commit();
        return Map.of("id", submissionId, "submitted", form.submit);
    }

    private Object saveOnlineAnswer(Context ctx, Connection conn, User user) throws Exception {
        conn.setAutoCommit(false);
        var quiz = quiz(conn, id(ctx, "quizId"), true);
        require(("admin".equals(user.role) || (!manage(user, quiz) && enrolled(conn, user, quiz))), 403, "Only enrolled students can submit answers.");
        require("online".equals(quiz.get("mode")), 400, "This quiz uses file submissions.");
        require(canSubmit(quiz, Instant.now()), 403, "The submission window is closed or has not opened.");
        var form = JSON.fromJson(ctx.body(), OnlineAnswerForm.class);
        require(form != null && form.question_version != null && form.question_version.intValue() == ((Number) quiz.get("question_version")).intValue(), 409, "The questions have changed. Reload the quiz before answering.");
        requireAttempt(conn, quiz, user);
        var questions = OnlineQuiz.read((String) quiz.get("questions_json"));
        OnlineQuiz.validateAnswers(questions, form.answers);
        var drafts = rows(conn, "SELECT id FROM quiz_submissions WHERE quiz_id=? AND user_id=? AND submitted_at IS NULL", quiz.get("id"), user.id);
        Object submissionId = (drafts.isEmpty() ? one(conn, "INSERT INTO quiz_submissions(quiz_id,user_id) VALUES (?,?) RETURNING id", quiz.get("id"), user.id) : drafts.get(0)).get("id");
        Instant now = Instant.now();
        require(canSubmit(quiz, now), 403, "The submission window has closed.");
        Map<String, Object> result = form.submit ? OnlineQuiz.grade(questions, form.answers) : null;
        update(conn, "UPDATE quiz_submissions SET online_answers=?,question_version=?,submitted_at=?,late=?,online_result=?,score=?,graded_at=? WHERE id=?",
            JSON.toJson(form.answers), form.question_version, form.submit ? now : null, form.submit && isLate(quiz, now), result == null ? null : JSON.toJson(result), result == null ? null : result.get("score"), form.submit ? now : null, submissionId);
        conn.commit();
        return Map.of("id", submissionId, "submitted", form.submit);
    }

    private int attemptsUsed(Connection conn, Object quizId, String userId) throws SQLException {
        return ((Number) one(conn, "SELECT COUNT(*) AS used FROM quiz_submissions WHERE quiz_id=? AND user_id=? AND submitted_at IS NOT NULL", quizId, userId).get("used")).intValue();
    }

    private void requireAttempt(Connection conn, Map<String, Object> quiz, User user) throws SQLException {
        require(attemptsUsed(conn, quiz.get("id"), user.id) < ((Number) quiz.get("max_attempts")).intValue(), 409, "You have used all attempts for this quiz.");
    }

    private void replaceFiles(Context ctx, Connection conn, long quizId, Long submissionId, List<Long> keepIds) throws Exception {
        replaceFiles(ctx, conn, quizId, submissionId, keepIds, false);
    }

    private void replaceFiles(Context ctx, Connection conn, long quizId, Long submissionId, List<Long> keepIds, boolean feedback) throws Exception {
        Set<Long> keep = new HashSet<>(keepIds == null ? List.of() : keepIds);
        var existing = files(conn, quizId, submissionId, feedback);
        Set<Long> owned = new HashSet<>();
        for (var file : existing) owned.add(((Number) file.get("id")).longValue());
        require(owned.containsAll(keep), 400, "Invalid attachment selection.");
        var uploads = ctx.uploadedFiles("files");
        require(keep.size() + uploads.size() <= 5, 400, "Use at most 5 files.");
        for (var file : existing) if (!keep.contains(((Number) file.get("id")).longValue())) update(conn, "DELETE FROM quiz_files WHERE id=?", file.get("id"));
        long total = 0;
        for (var file : existing) if (keep.contains(((Number) file.get("id")).longValue())) total += ((Number) file.get("size")).longValue();
        for (UploadedFile upload : uploads) {
            String name = upload.filename().replace('\\', '/');
            name = name.substring(name.lastIndexOf('/') + 1).replaceAll("[\\p{Cntrl}]", "");
            String extension = name.substring(name.lastIndexOf('.') + 1).toLowerCase(Locale.ROOT);
            require(TYPES.containsKey(extension) && name.length() <= 200, 400, "Unsupported file type or filename.");
            byte[] bytes;
            try (var stream = upload.content()) { bytes = stream.readNBytes(FILE_LIMIT + 1); }
            require(bytes.length > 0 && bytes.length <= FILE_LIMIT, 400, "Each file must be nonempty and no larger than 10 MB.");
            total += bytes.length;
            update(conn, "INSERT INTO quiz_files(quiz_id,submission_id,filename,media_type,content,is_feedback) VALUES (?,?,?,?,?,?)", quizId, submissionId, name, TYPES.get(extension), bytes, feedback);
        }
        require(total <= 30L * 1024 * 1024, 400, "Attachments must total no more than 30 MB.");
    }

    // A quiz needs a release date to be published. The due date is optional; without one, submissions stay open until the late deadline (if any) or indefinitely.
    static void validateSchedule(boolean published, Instant release, Instant due, Instant late) {
        require(!published || release != null, 400, "Select a release date before publishing.");
        require(due == null || release != null, 400, "Set a release date before setting a due date.");
        require(release == null || due == null || due.isAfter(release), 400, "Due date must be after release date.");
        require(late == null || due != null, 400, "Set a due date before allowing late submissions.");
        require(late == null || late.isAfter(due), 400, "Late deadline must be after due date.");
    }

    static boolean canSubmit(Map<String, Object> quiz, Instant now) {
        Instant release = time(quiz, "release_at"), due = time(quiz, "due_at"), late = time(quiz, "late_until");
        Instant end = late != null ? late : due;
        return bool(quiz, "published") && release != null && !now.isBefore(release)
            && (end == null || now.isBefore(end));
    }

    static boolean isLate(Map<String, Object> quiz, Instant now) {
        Instant due = time(quiz, "due_at");
        return due != null && !now.isBefore(due);
    }

    static String status(Map<String, Object> quiz, Instant now) {
        if (!bool(quiz, "published")) return "Draft";
        if (time(quiz, "release_at") == null || now.isBefore(time(quiz, "release_at"))) return "Scheduled";
        if (canSubmit(quiz, now)) return isLate(quiz, now) ? "Late submissions" : "Open";
        return "Closed";
    }

    static boolean manage(User user, Map<String, Object> target) {
        return "admin".equals(user.role) || ("instructor".equals(user.role) && user.username != null && user.username.equals(target.get("instructor")));
    }

    private boolean enrolled(Connection conn, User user, Map<String, Object> target) throws SQLException {
        return ("instructor".equals(user.role) && CourseScheduleApi.assigned(conn, user, ((Number)target.get("course_id")).longValue())) || !rows(conn, "SELECT 1 FROM enrollments WHERE course_id=? AND unique_id::text=?", target.get("course_id"), user.id).isEmpty();
    }

    private Map<String, Object> unit(Connection conn, long id) throws SQLException {
        return one(conn, "SELECT u.unit_id,u.course_id,c.instructor FROM course_units u JOIN courses c ON c.course_id=u.course_id WHERE u.unit_id=?", id);
    }

    private Map<String, Object> quiz(Connection conn, long id, boolean lock) throws SQLException {
        return one(conn, "SELECT q.*,u.course_id,u.title AS unit_title,c.title AS course_title,c.instructor FROM course_quizzes q JOIN course_units u ON u.unit_id=q.unit_id JOIN courses c ON c.course_id=u.course_id WHERE q.id=?" + (lock ? " FOR UPDATE OF q" : ""), id);
    }

    private List<Map<String, Object>> files(Connection conn, Object quizId, Object submissionId) throws SQLException {
        return files(conn, quizId, submissionId, false);
    }

    private List<Map<String, Object>> files(Connection conn, Object quizId, Object submissionId, boolean feedback) throws SQLException {
        return rows(conn, "SELECT id,filename,media_type,octet_length(content) AS size FROM quiz_files WHERE quiz_id=? AND is_feedback=? AND " +
            (submissionId == null ? "submission_id IS NULL" : "submission_id=?") + " ORDER BY id", submissionId == null ? new Object[]{quizId, feedback} : new Object[]{quizId, feedback, submissionId});
    }

    private AuthUser verifiedIdentity(Context ctx) throws Exception {
        String authorization = ctx.header("Authorization");
        require(authorization != null && authorization.startsWith("Bearer ") && authorization.length() < 16000, 401, "Please log in again.");
        var request = HttpRequest.newBuilder(URI.create(AUTH_URL + "/auth/v1/user")).timeout(Duration.ofSeconds(15))
            .header("apikey", AUTH_KEY).header("Authorization", authorization).GET().build();
        var response = HTTP.send(request, HttpResponse.BodyHandlers.ofString());
        require(response.statusCode() == 200, 401, "Your session has expired. Please log in again.");
        var auth = JSON.fromJson(response.body(), AuthUser.class);
        require(auth != null && auth.id != null, 401, "Invalid session.");
        return auth;
    }

    private User authenticate(Context ctx) throws Exception {
        var auth = verifiedIdentity(ctx);
        try (var conn = connection()) {
            var record = rows(conn, "SELECT username,role,email FROM users WHERE unique_id::text=?", auth.id);
            require(!record.isEmpty(), 403, "User profile not found.");
            require(record.size() == 1 && auth.email != null && auth.email.equalsIgnoreCase(String.valueOf(record.get(0).get("email")).trim()), 409, "Account association needs review. Please contact support.");
            return new User(auth.id, (String) record.get(0).get("username"), (String) record.get(0).get("role"));
        }
    }

    // Authenticated initialization is shared by password and Google sign-in.
    // Existing records are never re-linked or assigned a new role here.
    private void setupAccount(Context ctx) {
        ctx.header("Cache-Control", "no-store");
        try {
            var auth = verifiedIdentity(ctx);
            require(auth.email != null && !auth.email.isBlank(), 400, "A verified email is required.");
            var body = JSON.fromJson(ctx.body(), SetupAccount.class);
            try (var conn = connection()) {
                accountSetupResponse(ctx, initializeAccount(conn, auth, body));
            }
        } catch (Fault e) { error(ctx, e.code, e.getMessage()); }
        catch (com.google.gson.JsonParseException e) { error(ctx, 400, "Invalid account details."); }
        catch (Exception e) { error(ctx, 503, "Account setup is unavailable. Please try again."); }
    }
    static void accountSetupResponse(Context ctx, Map<String, Boolean> result) {
        ctx.contentType("application/json").result(JSON.toJson(new StructuredResponse("ok", null, result)));
    }
    static Map<String, Boolean> initializeAccount(Connection conn, AuthUser auth, SetupAccount body) throws Exception {
                conn.setAutoCommit(false);
                try {
                    // Serializes initialization, including username/email collision checks.
                    update(conn, "LOCK TABLE users, profile_attributes IN SHARE ROW EXCLUSIVE MODE");
                    var existing = rows(conn, "SELECT username,email,role FROM users WHERE unique_id::text=?", auth.id);
                    if (!existing.isEmpty()) {
                        require(existing.size() == 1 && auth.email.equalsIgnoreCase(String.valueOf(existing.get(0).get("email")).trim()), 409, "Account association needs review. Please contact support.");
                        require(Set.of("user", "instructor", "admin").contains(String.valueOf(existing.get(0).get("role"))), 409, "Your existing account role needs review. Please contact support.");
                        conn.commit();
                        return Map.of("ready", true);
                    }
                    require(rows(conn, "SELECT username FROM users WHERE lower(trim(email))=lower(?)", auth.email.trim()).isEmpty(), 409, "An existing account uses this email. Please contact support to restore its association.");
                    require(rows(conn, "SELECT uuid FROM profile_attributes WHERE uuid=? OR lower(trim(email))=lower(?)", auth.id, auth.email.trim()).isEmpty(), 409, "An existing profile needs review. Please contact support.");
                    if (body == null || body.role == null) {
                        conn.commit();
                        return Map.of("ready", false);
                    }
                    require(Set.of("user", "instructor").contains(body.role), 400, "Choose Student or Teacher.");
                    require(body.username != null && body.username.matches("[A-Za-z0-9_]{5,30}"), 400, "Use 5-30 letters, numbers or underscores for your username.");
                    require(rows(conn, "SELECT username FROM users WHERE lower(username)=lower(?)", body.username).isEmpty(), 409, "This username is already taken.");
                    update(conn, "INSERT INTO users(username,email,unique_id,role) VALUES(?,?,?,?)", body.username, auth.email, auth.id, body.role);
                    update(conn, "INSERT INTO profile_attributes(uuid,email,username,role) VALUES(?,?,?,?)", auth.id, auth.email, body.username, body.role);
                    conn.commit();
                    return Map.of("ready", true);
                } catch (Exception e) { conn.rollback(); throw e; }
    }
    record SetupAccount(String username, String role) {}

    void handle(Context ctx, Action action) {
        ctx.header("Cache-Control", "no-store");
        try {
            User user = authenticator.authenticate(ctx);
            try (var conn = connection()) {
                try {
                    Object result = action.run(conn, user);
                    if (result != null) ctx.contentType("application/json").result(JSON.toJson(new StructuredResponse("ok", null, result)));
                } catch (Exception e) {
                    if (!conn.getAutoCommit()) conn.rollback();
                    throw e;
                }
            }
        } catch (Fault e) { error(ctx, e.code, e.getMessage()); }
        catch (IllegalArgumentException | com.google.gson.JsonParseException | java.time.DateTimeException e) { error(ctx, 400, "Invalid quiz data."); }
        catch (Exception e) { System.err.println("Quiz request failed: " + e.getClass().getSimpleName()); error(ctx, 500, "Unable to complete the quiz request. Please try again."); }
    }

    private static void error(Context ctx, int code, String message) {
        ctx.status(code).contentType("application/json").result(JSON.toJson(new StructuredResponse("error", message, null)));
    }
    static long id(Context ctx, String key) { return Long.parseLong(ctx.pathParam(key)); }
    private static boolean bool(Map<String, Object> row, String key) { return Boolean.TRUE.equals(row.get(key)); }
    private static Instant time(Map<String, Object> row, String key) { return parseTime((String) row.get(key)); }
    private static Instant parseTime(String value) { return value == null || value.isBlank() ? null : Instant.parse(value); }
    static void require(boolean valid, int code, String message) { if (!valid) throw new Fault(code, message); }
    private static PreparedStatement prepare(Connection conn, String sql, Object... params) throws SQLException {
        var ps = conn.prepareStatement(sql);
        for (int i = 0; i < params.length; i++) {
            Object value = params[i];
            if (value instanceof Instant instant) ps.setTimestamp(i + 1, Timestamp.from(instant));
            else if (value instanceof byte[] bytes) ps.setBytes(i + 1, bytes);
            else ps.setObject(i + 1, value);
        }
        return ps;
    }
    static void update(Connection conn, String sql, Object... params) throws SQLException {
        try (var ps = prepare(conn, sql, params)) { ps.executeUpdate(); }
    }
    static List<Map<String, Object>> rows(Connection conn, String sql, Object... params) throws SQLException {
        try (var ps = prepare(conn, sql, params); var rs = ps.executeQuery()) {
            var result = new ArrayList<Map<String, Object>>();
            while (rs.next()) {
                var row = new LinkedHashMap<String, Object>();
                for (int i = 1; i <= rs.getMetaData().getColumnCount(); i++) {
                    Object value = rs.getObject(i);
                    row.put(rs.getMetaData().getColumnLabel(i), value instanceof Timestamp t ? t.toInstant().toString() : value);
                }
                result.add(row);
            }
            return result;
        }
    }
    static Map<String, Object> one(Connection conn, String sql, Object... params) throws SQLException {
        var values = rows(conn, sql, params);
        require(!values.isEmpty(), 404, "Quiz, unit or file not found.");
        return values.get(0);
    }
    static String calendarCourseScope(User user) {
        return "admin".equals(user.role) ? "CAST(? AS text) IS NOT NULL" : "instructor".equals(user.role) ? "? IN (SELECT c.instructor UNION SELECT ct.username FROM course_teachers ct WHERE ct.course_id=c.course_id)" : "EXISTS(SELECT 1 FROM enrollments e WHERE e.course_id=c.course_id AND e.unique_id::text=?)";
    }

    record User(String id, String username, String role) {}
    private record LiveLinkForm(String title, String url) {}
    record AuthUser(String id, String email) {}
    private static class QuizForm {
        String title, instructions, release_at, due_at, late_until, mode;
        Integer max_attempts;
        Long lesson_id;
        Long after_video_id;
        List<OnlineQuiz.Question> questions;
        boolean published;
        List<Long> keep_file_ids;
    }
    private static class AnswerForm { boolean submit; List<Long> keep_file_ids; }
    private static class ResourceForm { String title, url, description; }
    private static class OnlineAnswerForm { boolean submit; Integer question_version; List<Integer> answers; }
    private static class GradeForm { Double score; String feedback; List<Long> keep_file_ids; }
    static class Fault extends RuntimeException {
        final int code;
        Fault(int code, String message) { super(message); this.code = code; }
    }
    interface Action { Object run(Connection conn, User user) throws Exception; }
    interface Authenticator { User authenticate(Context ctx) throws Exception; }
}