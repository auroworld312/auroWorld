package auroWorld.backend;

/**
 * Hello world!
 *
 */
import java.util.Arrays;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.HashMap;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import io.javalin.Javalin;
import io.javalin.http.Context;
import io.javalin.http.UploadedFile;
import io.javalin.http.staticfiles.Location;
import java.io.IOException;

// import org.json.JSONArray;
// import org.json.JSONParser;
// import org.json.JSONElement;

import com.google.gson.Gson;

//DATABASE_URI="jdbc:postgresql://aws-0-us-west-2.pooler.supabase.com:6543/postgres?user=postgres.rduempiojxizkwwbzaml&password=[YOURPASSWORD]&sslmode=require" mvn exec:java
public class App 
{
    //google_client_id is the id for the google oauth from the google cloud project
    private static final Gson gson = new Gson();
    private static final String GOOGLE_CLIENT_ID=
    "134970251770-d7nviqn0qn0p0qpll7ru770kf2ntqu1h.apps.googleusercontent.com";

    //class for pulling information from google account
    private static final class SessionData {
        // final String userId;
        final String email;
        final String firstName;
        final String lastName;
        final boolean isAdmin;   // you can wire this via env if you like

        SessionData(String email, String firstName, String lastName, boolean isAdmin) {
            // this.userId = userId;
            this.email = email;
            this.firstName = firstName;
            this.lastName = lastName;
            this.isAdmin = isAdmin;
        }
    }
    //class for pulling together session data objects 
    private static final class SessionManager {
        private static final Map<String, SessionData> SESSIONS = new ConcurrentHashMap<>();

        static String create(SessionData data) {
            String token = UUID.randomUUID().toString();
            SESSIONS.put(token, data);
            return token;
        }

        static SessionData get(String token) {
            return SESSIONS.get(token);
        }
    }
    private static final class GoogleAccountRequest{
        public String username;
        public String email;
        public String user_uuid;
        public String firstname;
        public String lastname;
    }
    private static final class CreateAccountRequest{
        public String username;
        public String email;
        public String user_uuid;
    }
    public static final class LoginRequest {
        public String idToken;
    }
    private static final class EnrollRequest {
      public String user_uuid;
    }
    private static final class CheckVideoRequest {
        public String videoFilepath;
        public String fileTitle;
    }
    //class for grabbing infromation from google account you use to sign in 
    private static final class GoogleTokenInfo {
        public String aud;
        public String iss;
        public String email;
        public String hd;
        public String sub;
        public String given_name;
        public String family_name;
        public String email_verified;
    }
    private static final class CreateFileRequest{
        public String user_uuid;
        public String filename;
        public int msgId;
    }
    private static final class ChangeFileRequest{
        public String filename;
    }
    private static final class CreateVoteRequest{
        public String user_uuid;
    }
    private static final class CommentVoteRequest{
        public String user_uuid;
    }
    private static final class DeleteMessageRequest{
        public String userUuid;
    }
    //body class for creating a new post/message
    private static final class CreateMessageRequest {
        public String user_uuid;
        public String subject;
        public String message;
    }   

    //class for pulling comment body data from frontend
    private static final class CreateCommentRequest {
        public String user_uuid;
        public String comment;
    }
    //class for updating message
    private static final class CreateUpdateRequest{
        public String subject;
        public String message;
    }
    private static final class ChangeCommentRequest{
        public String comment;
    }

    private static final class DeleteCourseRequest{
        public String user_uuid;
    }
    private static final class CreateCourseRequestV2{
        public Integer unitCount;
        public String title;
        public String thumbnail;
        public String description;
        public String instructor;
        public String level;
    }
    private static final class CreateCourseRequest{
        public Integer unitCount;
        public String title;
        public String thumbnail;
        public String paymentUrl;
        public String description;
        public String instructor;
        public String times;
        public String startDate;
        public String level;
        public String price;
        public String live_url;
        public String daysOfWeek;
    }
    private static final class ChangeCourseRequestV2{
        public String title;
        public String thumbnail;
        public boolean updateThumbnail;
        public String description;
        public String instructor;
        public String level;
    }
    private static final class ChangeCourseRequest{
        public String title;
        public String thumbnail;
        public String paymentUrl;
        public boolean updateThumbnail;
        public String description;
        public String instructor;
        public String times;
        public String startDate;
        public String level;
        public String price;
        public String liveUrl;
        public String daysOfWeek;   // NEW
    }
    private static final class CreateLessonRequest{
        public String lessonTitle;
        public String lessonDescription;
    }
    private static final class CreateUnitRequest{
        public String unitName;
        public String sortOrder;
    }
    private static final class AddUnitMaterial{
        public String filepath;
        public String title;
    }
    private static final class SwapUnitMaterial{
        public int vid1;
        public int vid2;
        public String videoTitle1;
        public String videoTitle2;
    }
    private static final class DeleteUnitRequest{
        public int unit_id;
    }   
    private static final class ChangeRoleRequest{
        public String username;
        public String role;
        public String unique_id;
    }
    private static final class ReportProblem{
        public String description;
        public String title;
        public String filepath;
        public String uuid;
    }
    //function for getting session token from window
    private static SessionData requireSession(Context ctx) {
        String token = ctx.header("X-Session-Token");
        if (token == null) {
            ctx.status(401);
            ctx.contentType("application/json");
            ctx.result(gson.toJson(new StructuredResponse(
                    "error", "missing session token", null)));
            return null;
        }
        SessionData s = SessionManager.get(token);
        if (s == null) {
            ctx.status(401);
            ctx.contentType("application/json");
            ctx.result(gson.toJson(new StructuredResponse(
                    "error", "invalid session", null)));
            return null;
        }
        return s;
    }
    //function for checking if you have a valid token
    private static GoogleTokenInfo verifyGoogleIdToken(String idToken) {
        System.out.println("verifyGoogleIdToken: starting HTTP call");
        HttpClient client = HttpClient.newHttpClient();
        HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create("https://oauth2.googleapis.com/tokeninfo?id_token=" + idToken))
                .GET()
                .build();
        try {
            HttpResponse<String> resp = client.send(req, HttpResponse.BodyHandlers.ofString());
            System.out.println("verifyGoogleIdToken: HTTP status = " + resp.statusCode());
            if (resp.statusCode() != 200) {
                return null;
            }
            GoogleTokenInfo info = gson.fromJson(resp.body(), GoogleTokenInfo.class);
            if (info == null) return null;

            if (!GOOGLE_CLIENT_ID.equals(info.aud)) {
                System.out.println("verifyGoogleIdToken: aud mismatch: " + info.aud);
                return null;
            }
            // if (info.hd == null || !ALLOWED_DOMAIN.equalsIgnoreCase(info.hd)) {
            //     System.out.println("verifyGoogleIdToken: hd mismatch: " + info.hd);
            //     return null;
            // }
            return info;
        } catch (IOException | InterruptedException e) {
            System.out.println("verifyGoogleIdToken ERROR: " + e);
            e.printStackTrace();
            return null;
        }
    }

    public static void main(String[] args) throws Exception{
        main_uses_database(args);
    }
    public static void main_uses_database( String[] args ) throws Exception{
        Database db = Database.getDatabase();
        if (db == null) {
            System.err.println("Failed to connect to DB, exiting.");
            return;
        }
        Javalin app = Javalin.create(config -> {
            config.http.maxRequestSize = 35L * 1024 * 1024;
            config.jetty.multipartConfig.maxFileSize(10, io.javalin.config.SizeUnit.MB);
            config.jetty.multipartConfig.maxTotalRequestSize(35, io.javalin.config.SizeUnit.MB);
            config.requestLogger.http((ctx, ms) -> {
                System.out.printf("%s%n", "=".repeat(42));
                System.out.printf(
                        "%s\t%s\t%s%nfull url: %s%n",
                        ctx.scheme(), ctx.method().name(), ctx.path(), ctx.fullUrl()
                );
            });

            // config.staticFiles.add(files -> {
            //     files.hostedPath = "/";
            //     String override = System.getenv("STATIC_LOCATION");
            //     if (override == null) {
            //         files.directory = "/public";
            //         files.location  = Location.CLASSPATH;
            //     } else {
            //         files.directory = override;
            //         files.location  = Location.EXTERNAL;
            //     }
            // });
            config.bundledPlugins.enableCors(cors -> {
                cors.addRule(it -> {
                    it.anyHost();
                    // it.allowMethod(io.javalin.http.HttpMethod.POST);
                });
            });
        });

        app.post("/newuser", ctx -> {
            ctx.status(410).contentType("application/json").result(gson.toJson(new StructuredResponse("error", "This account endpoint is retired. Please use the current sign-in page.", null)));
        });

        app.get("/profile_attributes/{uuid}",ctx->{
            ctx.status(200);
            ctx.contentType("application/json");

            String UUID = ctx.pathParam("uuid");

            Database.ProfilePublicData profile = db.getProfileAtts(UUID);

            ctx.result(gson.toJson(new StructuredResponse("ok",null,profile)));
        });

        app.post("/profile_attributes", ctx -> {
            ctx.status(410).contentType("application/json").result(gson.toJson(new StructuredResponse("error", "This account endpoint is retired. Please use the current sign-in page.", null)));
        });

        app.get("/username/{uuid}", ctx->{
            ctx.status(200);
            ctx.contentType("application/json");
            // System.out.println("ctx body for finding username from uuid : "+ctx.body());

            String user_uuid=ctx.pathParam("uuid");
            // System.out.println("ABout to check which username is to that uuid");

            String username=db.grabUsernameFromUuid(user_uuid);
            // System.out.println(username);
            if(username==null){
                ctx.result(gson.toJson(new StructuredResponse("cant find corresponding username",null,null)));
            }
            else{
                ctx.result(gson.toJson(new StructuredResponse("ok",null,username)));
            }
        });

        app.get("/user_username/{username}",ctx->{
            ctx.status(200);
            ctx.contentType("application/json");
            // System.out.println("ctx body for checking username : "+ctx.body());

            String username=ctx.pathParam("username");

            // System.out.println("ABout to check if username already registered");

            //boolean result = db.usernameExists(cur.username);
            boolean result=db.usernameExists(username);

            // System.out.println(result);

            if(result==true){
                ctx.result(gson.toJson(new StructuredResponse("account with "+username+" already exists",null,result)));
            }
            else{
                ctx.result(gson.toJson(new StructuredResponse("ok",null,result)));
            }
            
        });

        app.get("/user_email/{email}",ctx->{
            ctx.status(200);
            ctx.contentType("application/json");
            System.out.println("ctx body for checking email : "+ctx.body());

            String email=ctx.pathParam("email");

            System.out.println("ABout to check if email already registered");

            //boolean result = db.emailExists(cer.email);
            boolean result=db.emailExists(email);

            System.out.println(result);

            if(result==true){
                ctx.result(gson.toJson(new StructuredResponse("account with "+email+" already exists",null,result)));
            }
            else{
                ctx.result(gson.toJson(new StructuredResponse("ok",null,result)));
            }
            
        });

        app.post("/auth/newuser", ctx -> {
            ctx.status(410).contentType("application/json").result(gson.toJson(new StructuredResponse("error", "This account endpoint is retired. Please use the current sign-in page.", null)));
        });

        app.get("/users/{userId}/messages", ctx->{
            ctx.status(200);
            ctx.contentType("application/json");

            String userid=ctx.pathParam("userId");

            ArrayList<Database.MessageData> my_msgs = db.selectUserMessages(userid);

            StructuredResponse resp = new StructuredResponse(
                    "ok",
                    null,
                    my_msgs
            );

            ctx.result(gson.toJson(resp));

        });

        app.get("/messages", ctx ->{
            ctx.status(200);
            ctx.contentType("application/json");

            ArrayList<Database.MessageData> msgs = db.selectAllMessages();

            StructuredResponse resp = new StructuredResponse(
                "ok",
                null,
                msgs
            );

            ctx.result(gson.toJson(resp));
        });

        app.delete("delete/message/{msg_id}",ctx ->{
            SessionData session = requireSession(ctx);

            ctx.contentType("application/json");

            int msgId = Integer.parseInt(ctx.pathParam("msg_id"));

            DeleteMessageRequest dmr = gson.fromJson(ctx.body(), DeleteMessageRequest.class);

            if (dmr==null || dmr.userUuid ==null){
                ctx.status(400);
                ctx.result(gson.toJson(new StructuredResponse("error","missing message attribute",null)));
                return;
            }
            String filepath = db.getMessageFilepath(msgId);
            System.out.println(filepath);

            int result = db.deleteMessageAndComments(msgId);
            System.out.println(result);

            if(result==-1){
                ctx.status(500);
                ctx.result(gson.toJson(new StructuredResponse("error", "failed to delete message", null)));
            }
            else{
                ctx.result(gson.toJson(new StructuredResponse("ok","deleted message and files and commetns",filepath)));
            }
            return;
        });

        app.post("/messages", ctx -> {
            SessionData session = requireSession(ctx);
            // // if (session == null) return;   // requireSession already sends error JSON
            // String userId = cache.get(ctx.header("X-Session-Token")).toString();
            // if(userId==null){
            //     return;
            // }

            ctx.contentType("application/json");

            CreateMessageRequest req = gson.fromJson(ctx.body(), CreateMessageRequest.class);

            if (req == null || req.user_uuid ==null || req.subject == null || req.message == null ||
                req.subject.trim().isEmpty() || req.message.trim().isEmpty()) {
                ctx.status(400);
                ctx.result(gson.toJson(new StructuredResponse(
                        "error", "missing subject or message or uuid", null)));
                return;
            }
            System.out.println("user_uuid="+req.user_uuid);
            int newId = db.insertMessage(req.user_uuid, req.subject.trim(), req.message.trim());

            // int newId = db.insertMessage(session.userId, req.subject.trim(), req.message.trim());

            if (newId < 0) {
                ctx.status(500);
                ctx.result(gson.toJson(new StructuredResponse(
                        "error", "failed to create message", null)));
                return;
            }

            Map<String, Object> payload = new HashMap<>();
            payload.put("msgId", newId);

            ctx.status(201);
            ctx.result(gson.toJson(new StructuredResponse("ok", null, payload)));
        });

        app.post("/files", ctx->{
            SessionData session = requireSession(ctx);

            ctx.contentType("application/json");

            CreateFileRequest req = gson.fromJson(ctx.body(),CreateFileRequest.class);

            //System.out.println("CreateFileRequest req= "+req.filename+" "+req.msgId);

            if(req==null || req.user_uuid ==null ||req.filename==null || req.filename.trim().isEmpty() || req.msgId==0){
                ctx.status(400);
                ctx.result(gson.toJson(new StructuredResponse(
                    "error","missing filename",null)));
                return;
            }

            int newId=db.insertFileToTable(req.user_uuid,req.filename.trim(),req.msgId,"posts/"+req.msgId+"/"+req.filename.trim());

            if(newId<0){
                ctx.status(500);
                ctx.result(gson.toJson(new StructuredResponse("error","failed to upload file",null)));
                return;
            }

            Map<String, Object> payload = new HashMap<>();
            payload.put("file_id",newId);
            
            ctx.status(201);
            ctx.result(gson.toJson(new StructuredResponse("ok",null,payload)));

        });

        app.get("/file/{msg_id}",ctx->{
            ctx.status(200);
            ctx.contentType("application/json");

            int msg_id=Integer.parseInt(ctx.pathParam("msg_id"));

            System.out.println(msg_id);

            String filename=db.grabFilename(msg_id);

            if(filename==null){
                ctx.result(gson.toJson(new StructuredResponse("no filename entry for that message",null,null)));
            }
            else{
                ctx.result(gson.toJson(new StructuredResponse("ok",null,filename)));
            }
        });

        app.get("/files/mymessages/{user_uuid}", ctx->{
            ctx.status(200);
            ctx.contentType("application/json");

            String user_uuid = ctx.pathParam("user_uuid");

            ArrayList<Database.FileData> files = db.grabMyFilenames(user_uuid);

            StructuredResponse resp = new StructuredResponse(
                    "ok",
                    null,
                    files
            );

            ctx.result(gson.toJson(resp));
        });

        app.post("/messages/{id}/comments", ctx -> {
            // // Require login
            SessionData session = requireSession(ctx);
            // // if (session == null) return;   // requireSession already sends error JSON
            // if (session == null) return;

            ctx.contentType("application/json");

            int msgId = Integer.parseInt(ctx.pathParam("id"));
            System.out.println("MESSAGE ID:"+msgId);
            CreateCommentRequest req = gson.fromJson(ctx.body(), CreateCommentRequest.class);

            if (req == null || req.user_uuid==null ||req.comment == null || req.comment.trim().isEmpty()) {
                ctx.status(400);
                ctx.result(gson.toJson(new StructuredResponse(
                        "error", "missing comment", null)));
                return;
            }

            // int newId = db.insertComment(msgId, session.userId, req.comment.trim());
            int newId = db.insertComment(msgId, req.user_uuid, req.comment.trim());
            
            if (newId < 0) {
                ctx.status(500);
                ctx.result(gson.toJson(new StructuredResponse(
                        "error", "failed to create comment", null)));
                return;
            }

            // Map<String, Object> payload = new HashMap<>();
            // payload.put("commentId", newId);

            ctx.status(201);
            ctx.result(gson.toJson(new StructuredResponse("ok", null, newId)));
        });

        app.get("/likedcomments/{uuid}",ctx->{
            ctx.status(200);
            ctx.contentType("application/json");

            String uuid = ctx.pathParam("uuid");

            ArrayList<Integer> likedComments = db.getLikedComments(uuid);

            ctx.result(gson.toJson(new StructuredResponse("ok",null,likedComments)));
        });

        app.get("/likedmessages/{uuid}",ctx->{
            ctx.status(200);
            ctx.contentType("application/json");

            String uuid = ctx.pathParam("uuid");

            ArrayList<Integer> likedPosts = db.getLikedPosts(uuid);

            ctx.result(gson.toJson(new StructuredResponse("ok",null,likedPosts)));
        });

        app.put("/vote_messages/{msg_id}", ctx->{
            ctx.status(200);
            ctx.contentType("application/json");

            CreateVoteRequest cvr = gson.fromJson(ctx.body(),CreateVoteRequest.class);

            if (cvr==null || cvr.user_uuid ==null){
                ctx.status(400);
                System.out.println("cvr:" +cvr);
                System.out.println("cvr useruuid: "+cvr.user_uuid);
                ctx.result(gson.toJson(new StructuredResponse(
                        "error", "missing uuid to do upvote for post", null)));
                return;
            }

            int msgId= Integer.parseInt(ctx.pathParam("msg_id"));
            
            int result = db.voteMessageTable(msgId, cvr.user_uuid, 1);

            StructuredResponse resp = (result == -1)
                    ? new StructuredResponse("error", "vote failed", null)
                    : new StructuredResponse("ok", "vote succeeded", result);
            
            ctx.result(gson.toJson(resp));
        });

        app.put("/vote_comments/comment/{comment_id}/msg/{msg_id}", ctx->{
            ctx.status(200);
            ctx.contentType("application/json");

            CommentVoteRequest cvr = gson.fromJson(ctx.body(),CommentVoteRequest.class);

            if (cvr==null || cvr.user_uuid ==null){
                ctx.status(400);
                System.out.println("cvr:" +cvr);
                System.out.println("cvr useruuid: "+cvr.user_uuid);
                ctx.result(gson.toJson(new StructuredResponse(
                        "error", "missing uuid to do upvote for post", null)));
                return;
            }

            int comment_id= Integer.parseInt(ctx.pathParam("comment_id"));
            int msgId = Integer.parseInt(ctx.pathParam("msg_id"));
            
            int result = db.voteCommentTable(comment_id, cvr.user_uuid, 1, msgId);

            StructuredResponse resp = (result == -1)
                    ? new StructuredResponse("error", "comment vote failed", null)
                    : new StructuredResponse("ok", "comment vote successful", result);
            
            ctx.result(gson.toJson(resp));
        });

        app.get("/messages/{msg_id}", ctx -> {
            // // Require login
            // SessionData session = requireSession(ctx);
            // // if (session == null) return;   // requireSession already sends error JSON
            // String userId = cache.get(ctx.header("X-Session-Token")).toString();
            // if(userId==null){
            //     return;
            // }

            ctx.status(200);
            ctx.contentType("application/json");

            int msgId = Integer.parseInt(ctx.pathParam("msg_id"));
            //String cacheKey = "message_" + msgId;

            //String cached = (String)cache.get(cacheKey);


            Database.MessageData msg = db.selectMessage(msgId);

            StructuredResponse resp = (msg == null)
                    ? new StructuredResponse("error", "Message not found", null)
                    : new StructuredResponse("ok", null, msg);

            String json = gson.toJson(resp);

            // if (msg != null) {
            //     cache.set(cacheKey, 3600, json);
            // }

            ctx.result(json);
        });

        app.put("/messages/{id}",ctx->{
            ctx.status(200);
            ctx.contentType("application/json");

            int msgId=Integer.parseInt(ctx.pathParam("id"));

            CreateUpdateRequest cur = gson.fromJson(ctx.body(), CreateUpdateRequest.class);

            if (cur == null || cur.subject ==null || cur.message == null) {
                ctx.result(gson.toJson(new StructuredResponse(
                        "error", "missing message subject or message", null)));
                return;
            }

            int result = db.updatePost(msgId, cur.subject, cur.message);

            StructuredResponse resp = (result == -1 || result == 0)
                    ? new StructuredResponse("error", "post update failed", null)
                    : new StructuredResponse("ok", null, "updated");

            ctx.result(gson.toJson(resp));
        });

        app.put("put/comment/{comid}", ctx->{
            ctx.status(200);
            ctx.contentType("application/json");

            int comId=Integer.parseInt(ctx.pathParam("comid"));

            ChangeCommentRequest ccr = gson.fromJson(ctx.body(),ChangeCommentRequest.class);

            if(ccr==null || ccr.comment==null){
                ctx.result(gson.toJson(new StructuredResponse(
                        "error", "missing comment", null)));
                return;
            }
            int result = db.updateComment(comId,ccr.comment);

            StructuredResponse resp = (result == -1 || result == 0)
                    ? new StructuredResponse("error", "comment update failed", null)
                    : new StructuredResponse("ok", null, "updated");

            ctx.result(gson.toJson(resp));
        });

        app.delete("delete/comment/{comid}",ctx->{
            ctx.status(200);
            ctx.contentType("application/json");

            int comId=Integer.parseInt(ctx.pathParam("comid"));

            int result = db.deleteComment(comId);

            StructuredResponse resp = (result == -1 || result == 0)
                    ? new StructuredResponse("error", "comment delete failed", null)
                    : new StructuredResponse("ok", "commetn deleted", null);

            ctx.result(gson.toJson(resp));
        });


        app.get("/messages/{id}/comments", ctx -> {
            ctx.status(200);
            ctx.contentType("application/json");

            int msgId = Integer.parseInt(ctx.pathParam("id"));

            ArrayList<Database.CommentData> comments = db.selectComments(msgId);

            StructuredResponse resp = new StructuredResponse("ok", null, comments);

            String json = gson.toJson(resp);
            // cache.set(cacheKey, 30, json);
            ctx.result(json);

            ctx.result(gson.toJson(resp));
        });

        app.get("/profile/{userId}", ctx -> {
            ctx.status(200);
            ctx.contentType("application/json");

            String targetId = ctx.pathParam("userId");

            // System.out.println("targetId = "+targetId);

            Database.ProfilePublicData profile = db.selectPublicProfile(targetId);

            // System.out.println("profile: "+profile);

            StructuredResponse resp = (profile == null)
                    ? new StructuredResponse("error", "profile not found", null)
                    : new StructuredResponse("ok", null, profile);
            
            String json = gson.toJson(resp);
            //cache.set(cacheKey, 300, json);

            ctx.result(gson.toJson(resp));
        });

    app.delete("/report/{id}",ctx->{

        ctx.status(200);
        ctx.contentType("application/json");

        int reportId=Integer.parseInt(ctx.pathParam("id"));

        int result = db.deleteReport(reportId);

        StructuredResponse resp = (result == -1 || result == 0)
                ? new StructuredResponse("error", "report delete failed", null)
                : new StructuredResponse("ok", "report deleted", null);

        ctx.result(gson.toJson(resp));
    });

    app.get("/reports",ctx->{
        ctx.status(200);
        ctx.contentType("application/json");

        ArrayList<Database.ReportData> reports = db.selectReports();

        StructuredResponse resp = new StructuredResponse("ok", null, reports);

        String json = gson.toJson(resp);

        ctx.result(gson.toJson(resp));
    });

    app.post("/report-problem",ctx->{
        ctx.status(201);
        ctx.contentType("application/json");

        ReportProblem rp = gson.fromJson(ctx.body(),ReportProblem.class);

        if(rp == null || rp.title==null || rp.description==null){
            ctx.result(gson.toJson(new StructuredResponse(
                "error","missing attribute",null
            )));
            return;
        }

        int success = db.addProblemReport(rp.title,rp.description,rp.filepath,rp.uuid);

        if(success==-1){
            ctx.result(gson.toJson(new StructuredResponse("adding report failed", null, success)));
        }
        else{
            ctx.result(gson.toJson(new StructuredResponse("ok", null, success)));
        }
    });

    app.delete("/report-problem/{report_id}",ctx->{
        ctx.status(200);
        ctx.contentType("application/json");

        int reportId = Integer.parseInt(ctx.pathParam("report_id"));

        int success = db.deleteProblemReport(reportId);

        if(success==-1){
            ctx.result(gson.toJson(new StructuredResponse("deleting report failed", null, success)));
        }
        else{
            ctx.result(gson.toJson(new StructuredResponse("ok", null, success)));
        }
    });

    app.put("/change/role", ctx -> {
            ctx.status(410).contentType("application/json").result(gson.toJson(new StructuredResponse("error", "This account endpoint is retired. Please use the current sign-in page.", null)));
        });

    app.put("/change-role/{uuid}",ctx->{
        ctx.status(200);
        ctx.contentType("application/json");

        String uuid = ctx.pathParam("uuid");

        ChangeRoleRequest crr = gson.fromJson(ctx.body(), ChangeRoleRequest.class);

        if (crr == null || crr.role ==null) {
            ctx.result(gson.toJson(new StructuredResponse(
                    "error", "missing role", null)));
            return;
        }

        int success = db.changeUserRoleNoUsername(uuid, crr.role);

        if(success==-1){
            ctx.result(gson.toJson(new StructuredResponse("changing user role failed", null, success)));
        }
        else{
            ctx.result(gson.toJson(new StructuredResponse("ok", null, success)));
        }
    });

    app.get("/userdata/{uuid}",ctx->{
        ctx.status(200);
        ctx.contentType("application/json");

        String uuid = ctx.pathParam("uuid");
        // System.out.println(uuid);

        Database.UserData user = db.getUserAttributes(uuid);

        // System.out.println("user: "+user);

        StructuredResponse resp = new StructuredResponse("ok",null,user);
        ctx.result(gson.toJson(resp));
    });

    app.get("/all/instructors",ctx->{
        ctx.status(200);
        ctx.contentType("application/json");

        List<Database.UserData> instructors = db.grabAllInstructors();

        ctx.result(gson.toJson(new StructuredResponse("ok",null,instructors)));
    });

    app.get("/get/allusers",ctx->{
        ctx.status(200);
        ctx.contentType("application/json");

        List<Database.UserData> userlist = db.grabAllUsernames();

        ctx.result(gson.toJson(new StructuredResponse("ok",null,userlist)));
    });

    app.put("edit/lesson/{lessonId}",ctx->{
        ctx.status(200);
        ctx.contentType("application/json");

        int lessonId = Integer.parseInt(ctx.pathParam("lessonId"));

        CreateLessonRequest clr = gson.fromJson(ctx.body(),CreateLessonRequest.class);

        if(clr==null || clr.lessonTitle==null || clr.lessonDescription==null){
            System.out.println(clr);
            System.out.println(clr.lessonTitle);
            System.out.println(clr.lessonDescription);
            ctx.result(gson.toJson(new StructuredResponse(
                        "error", "missgin lesson feature", null)));
                return;
        }

        int success = db.editLesson(lessonId, clr.lessonTitle, clr.lessonDescription);

        if(success==-1){
            ctx.result(gson.toJson(new StructuredResponse("editing lesson failed", null, success)));
        }
        else{
            ctx.result(gson.toJson(new StructuredResponse("ok", null, success)));
        }

    });

    app.delete("/delete/lesson/{lessonId}",ctx->{
        ctx.status(200);
        ctx.contentType("application/json");

        int lessonId = Integer.parseInt(ctx.pathParam("lessonId"));

        int result = db.deleteLesson(lessonId);

        if(result==-1){
            ctx.result(gson.toJson(new StructuredResponse("deleting lesson failed",null,result)));
        }
        else{
            ctx.result(gson.toJson(new StructuredResponse("ok",null,result)));
        }
    });

    app.get("/unit/{uId}/getlessons",ctx->{
        ctx.status(200);
        ctx.contentType("application/json");

        int unitId = Integer.parseInt(ctx.pathParam("uId"));

        ArrayList<Database.LessonData> lessons = db.getLessonData(unitId);

        ctx.result(gson.toJson(new StructuredResponse("ok",null,lessons)));
    });

    app.put("/swaplessons",ctx->{
        ctx.status(200);
        ctx.contentType("application/json");

        String ctxString = ctx.body();

        // System.out.println("ctxstring = "+ctxString);

        String regex = "[,]";
        String[] idArray = ctxString.split(regex);

        // System.out.println("idArray ="+Arrays.toString(idArray));

        int lesson1 = Integer.parseInt(idArray[0]);
        int lesson2 = Integer.parseInt(idArray[1]);
        int sortNum1 = Integer.parseInt(idArray[2]);
        int sortNum2 = Integer.parseInt(idArray[3]);

        // System.out.println("final ids are "+uId1+" and "+uId2);

        int swapResult=db.swapLessons(lesson1, lesson2, sortNum1, sortNum2);

        if(swapResult <0){
            ctx.result(gson.toJson(new StructuredResponse("fail", null, swapResult)));
        }
        else{
            ctx.result(gson.toJson(new StructuredResponse("ok", null, swapResult)));
        }
    });

    app.post("/course/{courseId}/unit/{uId}/addlesson/{sortIndex}",ctx->{
        ctx.status(200);
        ctx.contentType("application/json");

        int courseId = Integer.parseInt(ctx.pathParam("courseId"));
        int unitId = Integer.parseInt(ctx.pathParam("uId"));
        int sortIndex = Integer.parseInt(ctx.pathParam("sortIndex"));

        CreateLessonRequest crl = gson.fromJson(ctx.body(), CreateLessonRequest.class);

        if(crl==null || crl.lessonTitle == null || crl.lessonDescription == null){
            System.out.println(crl);
            System.out.println(crl.lessonTitle);
            System.out.println(crl.lessonDescription);
            ctx.result(gson.toJson(new StructuredResponse(
                        "error", "missing lesson feature", null)));
                return;
        }
        int lessonId = db.createLesson(courseId, unitId, sortIndex, crl.lessonTitle, crl.lessonDescription);

        ctx.result(gson.toJson(new StructuredResponse("ok",null,lessonId)));
    });

    // String json = "[\"int\"]";
        // JSONArray jsonArray = JSONParser.parseString(json).getAsJsonArray();
        // ArrayList<DeleteUnitRequest> unitList = new ArrayList<>();
        // for (JSONElement element : jsonArray) {
        //     DeleteUnitRequest obj = new Gson().fromJson(element, DeleteUnitRequest.class);
        //     System.out.println("current obj ="+obj);
        //     unitList.add(obj);
        // }
        // System.out.println("unit list = "+unitList);

    app.post("/delete/units/course/{cId}",ctx->{
        ctx.status(200);
        ctx.contentType("application/json");

        int courseId = Integer.parseInt(ctx.pathParam("cId"));

        String ctxString = ctx.body();

        // System.out.println("ctxString ="+ctxString);

        String regex = "[,]";
        String[] idArray = ctxString.split(regex);

        // System.out.println("idArray ="+Arrays.toString(idArray));

        ArrayList<Integer> idArrayList = new ArrayList<>();

        for(int i=0;i<idArray.length;i++){
            // System.out.println("idArray["+i+"]="+idArray[i]);
            idArrayList.add(Integer.parseInt(idArray[i]));
        }

        // System.out.println("final idArrayList="+idArrayList);

        int result = db.deleteUnits(courseId, idArrayList);

        if(result < 0){
            ctx.result(gson.toJson(new StructuredResponse("fail", null, result)));
        }
        else{
            ctx.result(gson.toJson(new StructuredResponse("ok", null, result)));
        }
    });

    app.put("/course/{cId}/swapunits",ctx->{
        ctx.status(200);
        ctx.contentType("application/json");

        // int courseId = Integer.parseInt(ctx.pathParam("cId"));

        String ctxString = ctx.body();

        // System.out.println("ctxString ="+ctxString);

        String regex = "[,]";
        String[] idArray = ctxString.split(regex);

        // System.out.println("idArray ="+Arrays.toString(idArray));

        int uId1 = Integer.parseInt(idArray[0]);
        int uId2 = Integer.parseInt(idArray[1]);
        int sortNum1 = Integer.parseInt(idArray[2]);
        int sortNum2 = Integer.parseInt(idArray[3]);

        // System.out.println("final ids are "+uId1+" and "+uId2);

        int swapResult=db.swapUnits(uId1, uId2, sortNum1, sortNum2);

        if(swapResult <0){
            ctx.result(gson.toJson(new StructuredResponse("fail", null, swapResult)));
        }
        else{
            ctx.result(gson.toJson(new StructuredResponse("ok", null, swapResult)));
        }
    });

    app.post("/course_units/{id}",ctx->{
        ctx.status(200);
        ctx.contentType("application/json");

        int courseId = Integer.parseInt(ctx.pathParam("id"));

        System.out.println("ctx body: "+ctx.body());

        CreateUnitRequest unitReq = gson.fromJson(ctx.body(), CreateUnitRequest.class);

        if(unitReq==null || unitReq.unitName==null || unitReq.sortOrder==null){
            System.out.println(unitReq);
            System.out.println(unitReq.unitName);
            System.out.println(unitReq.sortOrder);
            ctx.result(gson.toJson(new StructuredResponse(
                        "error", "missgin unit feature", null)));
                return;
        }

        int sortOrder = Integer.parseInt(unitReq.sortOrder);

        System.out.println("sort order = "+sortOrder);

        int unitId=db.createUnit(unitReq.unitName, sortOrder, courseId);

        if(unitId <0){
            ctx.result(gson.toJson(new StructuredResponse("fail", null, unitId)));
        }
        else{
            ctx.result(gson.toJson(new StructuredResponse("ok", null, unitId)));
        }

    });
    app.put("/edit/unit/{unitId}",ctx->{
        ctx.status(200);
        ctx.contentType("application/json");

        int unitId = Integer.parseInt(ctx.pathParam("unitId"));

        CreateUnitRequest eur = gson.fromJson(ctx.body(), CreateUnitRequest.class);

        if(eur==null || eur.unitName==null || eur.unitName.trim().isEmpty()){
            ctx.result(gson.toJson(new StructuredResponse(
                        "error", "missing unit name", null)));
                return;
        }

        int success = db.editUnitTitle(unitId, eur.unitName.trim());

        if(success<=0){
            ctx.result(gson.toJson(new StructuredResponse("editing unit failed", null, success)));
        }
        else{
            ctx.result(gson.toJson(new StructuredResponse("ok", null, success)));
        }
    });
    app.get("/unit_videos/{id}/{title}", ctx->{
        ctx.status(200);
        ctx.contentType("application/json");

        String videoTitle = ctx.pathParam("title");
        int unitId = Integer.parseInt(ctx.pathParam("id"));

        boolean doesEntryExist = db.doesVideoTitleExist(unitId,videoTitle);

        ctx.result(gson.toJson(new StructuredResponse("ok", null, doesEntryExist)));
    });

    app.delete("/delete/unit_videos/unit/{unitId}/lesson/{lessonId}/videoId/{videoId}",ctx->{
        ctx.status(200);
        ctx.contentType("application/json");

        int unitId=Integer.parseInt(ctx.pathParam("unitId"));
        int lessonId = Integer.parseInt(ctx.pathParam("lessonId"));
        int videoId=Integer.parseInt(ctx.pathParam("videoId"));

        int result = db.deleteVideoEntry(videoId,lessonId, unitId);

        if(result<=0){
            ctx.result(gson.toJson(new StructuredResponse("error",null,null)));
        }
        else{
            ctx.result(gson.toJson(new StructuredResponse("ok",null,null)));
        }
    });

    app.put("/swapvideos",ctx->{
        ctx.status(200);
        ctx.contentType("application/json");

        String ctxString = ctx.body();

        // System.out.println("ctxString ="+ctxString);

        String regex = "[,]";
        String[] idArray = ctxString.split(regex);

        // System.out.println("idArray ="+Arrays.toString(idArray));

        int vId1 = Integer.parseInt(idArray[0]);
        int vId2 = Integer.parseInt(idArray[1]);
        int sortNum1 = Integer.parseInt(idArray[2]);
        int sortNum2 = Integer.parseInt(idArray[3]);

        int success= db.swapVideos(vId1, vId2, sortNum1,sortNum2);

        if(success==-1){
            ctx.result(gson.toJson(new StructuredResponse("swap failed", null, success)));
        }
        else{
            ctx.result(gson.toJson(new StructuredResponse("ok", null, success)));
        }

    });

    // app.get("/unit_videos/{id}/lessons/{lessonId}/getvideos",ctx->{
    //     ctx.status(200);
    //     ctx.contentType("application/json");

    //     int unitId = Integer.parseInt(ctx.pathParam("id"));
    //     int lessonId = Integer.parseInt(ctx.pathParam("lessonId"));

    //     ArrayList<>

    //     ctx.result(gson.toJson(new StructuredResponse("ok",null,lessonVideos)))
    // });

     app.get("/unit_videos/{id}/lesson/{lessonId}/{title}",ctx->{
        ctx.status(200);
        ctx.contentType("application/json");

        String videoTitle = ctx.pathParam("title");
        int unitId = Integer.parseInt(ctx.pathParam("id"));
        int lessonId = Integer.parseInt(ctx.pathParam("lessonId"));

        boolean doesLessonEntryExist = db.doesLessonVideoTitleExist(unitId,lessonId,videoTitle);

        ctx.result(gson.toJson(new StructuredResponse("ok", null, doesLessonEntryExist)));
    });

    app.post("/unit_videos/unit/{id}/lesson/{lessonId}",ctx->{
        ctx.status(200);
        ctx.contentType("application/json");

        int unitId = Integer.parseInt(ctx.pathParam("id"));
        int lessonId = Integer.parseInt(ctx.pathParam("lessonId"));

        AddUnitMaterial aum = gson.fromJson(ctx.body(), AddUnitMaterial.class);

        if(aum==null || aum.title==null || aum.filepath==null){
            System.out.println(aum);
            System.out.println(aum.title);
            System.out.println(aum.filepath);
             ctx.result(gson.toJson(new StructuredResponse(
                        "error", "missgin video attribute", null)));
                return;
        }

        // System.out.println("aum.filepath = "+aum.filepath);

        int videoId = db.addLessonVideo(unitId, lessonId, aum.title,aum.filepath);

        ctx.result(gson.toJson(new StructuredResponse("ok", null, videoId)));
    });

    app.post("/course_units/unit/{id}", ctx->{
        ctx.status(200);
        ctx.contentType("application/json");

        int unitId = Integer.parseInt(ctx.pathParam("id"));

        AddUnitMaterial aum = gson.fromJson(ctx.body(), AddUnitMaterial.class);

        if(aum==null || aum.title==null || aum.filepath==null){
            System.out.println(aum);
            System.out.println(aum.title);
            System.out.println(aum.filepath);
             ctx.result(gson.toJson(new StructuredResponse(
                        "error", "missgin video attribute", null)));
                return;
        }

        int videoId = db.addUnitVideo(unitId, aum.title,aum.filepath);

        ctx.result(gson.toJson(new StructuredResponse("ok", null, videoId)));
    });

     app.put("/courses/edit/{cId}", ctx ->{
        ctx.status(200);
        ctx.contentType("application/json");

        int courseId = Integer.parseInt(ctx.pathParam("cId"));

        ChangeCourseRequestV2 ccr = gson.fromJson(ctx.body(),ChangeCourseRequestV2.class);

        if (ccr == null || ccr.title ==null || ccr.description == null 
        || ccr.instructor==null|| ccr.level==null) {
            ctx.result(gson.toJson(new StructuredResponse(
                    "error", "missing course feature", null)));
            return;
        }

        if (ccr.updateThumbnail && ccr.thumbnail != null && (ccr.thumbnail.length() > 400000 || !(ccr.thumbnail.matches("data:image/jpeg;base64,[A-Za-z0-9+/]+={0,2}") || ccr.thumbnail.startsWith("https://") || ccr.thumbnail.startsWith("http://")))) {
            ctx.status(400).result(gson.toJson(new StructuredResponse("error", "Invalid course image", null)));
            return;
        }
        int id = db.editCourseInfoV2(courseId, ccr.title,ccr.description,ccr.instructor
            ,ccr.level,ccr.updateThumbnail, ccr.thumbnail);

        if(id<=0){
            ctx.result(gson.toJson(new StructuredResponse("error",null,id)));
        }
        else{
            ctx.result(gson.toJson(new StructuredResponse("ok", null, id)));
        }
    });

    // app.put("/courses/edit/{cId}", ctx ->{
    //     ctx.status(200);
    //     ctx.contentType("application/json");

    //     int courseId = Integer.parseInt(ctx.pathParam("cId"));

    //     ChangeCourseRequest ccr = gson.fromJson(ctx.body(),ChangeCourseRequest.class);

    //     if (ccr == null || ccr.title ==null || ccr.description == null 
    //     || ccr.instructor==null || ccr.times==null || ccr.startDate ==null || ccr.level==null
    //     || ccr.price==null || ccr.liveUrl==null) {
    //         ctx.result(gson.toJson(new StructuredResponse(
    //                 "error", "missing course feature", null)));
    //         return;
    //     }

    //     if (!CoursePayment.isValidUrl(ccr.paymentUrl)) {
    //         ctx.status(400).result(gson.toJson(new StructuredResponse("error", "Payment link must be a valid HTTP or HTTPS URL", null)));
    //         return;
    //     }
    //     if (ccr.paymentUrl != null) ccr.paymentUrl = ccr.paymentUrl.trim();
    //     if (ccr.updateThumbnail && ccr.thumbnail != null && (ccr.thumbnail.length() > 400000 || !(ccr.thumbnail.matches("data:image/jpeg;base64,[A-Za-z0-9+/]+={0,2}") || ccr.thumbnail.startsWith("https://") || ccr.thumbnail.startsWith("http://")))) {
    //         ctx.status(400).result(gson.toJson(new StructuredResponse("error", "Invalid course image", null)));
    //         return;
    //     }
    //     int id = db.editCourseInfo(courseId, ccr.title,ccr.description,ccr.instructor,ccr.times,ccr.startDate,
    //         ccr.level, ccr.price, ccr.liveUrl, ccr.daysOfWeek, ccr.updateThumbnail, ccr.thumbnail, ccr.paymentUrl);

    //     if(id<=0){
    //         ctx.result(gson.toJson(new StructuredResponse("error",null,id)));
    //     }
    //     else{
    //         ctx.result(gson.toJson(new StructuredResponse("ok", null, id)));
    //     }
    // });

    app.get("/filepaths/course/{courseId}",ctx->{
        ctx.status(200);
        ctx.contentType("application/json");
        int courseId = Integer.parseInt(ctx.pathParam("courseId"));

        ArrayList<String> filepaths = db.getCourseVideoFilepaths(courseId);

        System.out.println(filepaths);

        ctx.result(gson.toJson(new StructuredResponse("ok",null,filepaths)));
    });

    app.delete("/courses/{courseId}", ctx->{
        ctx.status(200);
        ctx.contentType("application/json");
        int courseId = Integer.parseInt(ctx.pathParam("courseId"));

        int result = db.deleteCourse(courseId);

        if(result==-1){
            ctx.result(gson.toJson(new StructuredResponse("deletion failed",null,result)));
        }
        else{
            ctx.result(gson.toJson(new StructuredResponse("ok",null,result)));
        }
    });

    app.post("/courses",ctx->{
        ctx.status(200);
        ctx.contentType("application/json");

        CreateCourseRequestV2 ccr = gson.fromJson(ctx.body(), CreateCourseRequestV2.class);

        if (ccr == null || ccr.title ==null || ccr.description == null 
        || ccr.instructor==null || ccr.level==null) {
            System.out.println(ccr);
            System.out.println(ccr.title);
            System.out.println(ccr.description);
            System.out.println(ccr.instructor);
            System.out.println(ccr.level);
            ctx.result(gson.toJson(new StructuredResponse(
                    "error", "missgin course feature", null)));
            return;
        }

        if (ccr.thumbnail != null && (ccr.thumbnail.length() > 400000 || !ccr.thumbnail.matches("data:image/jpeg;base64,[A-Za-z0-9+/]+={0,2}"))) {
            ctx.status(400).result(gson.toJson(new StructuredResponse("error", "Invalid course image", null)));
            return;
        }
        int unitCount = ccr.unitCount == null ? 0 : ccr.unitCount;
        if (unitCount < 0 || unitCount > 50) {
            ctx.status(400).result(gson.toJson(new StructuredResponse("error", "Choose between 0 and 50 initial units.", null)));
            return;
        }
       int id = db.createCourseV2(ccr.title,ccr.description,ccr.instructor,ccr.level,unitCount, ccr.thumbnail);
        if (id < 0) {
            ctx.status(500).result(gson.toJson(new StructuredResponse("error", "Course creation failed. Please try again.", null)));
            return;
        }

        ctx.result(gson.toJson(new StructuredResponse("ok", null, id)));
    });
    // app.post("/courses", ctx ->{
    //     ctx.status(200);
    //     ctx.contentType("application/json");

    //     CreateCourseRequest ccr = gson.fromJson(ctx.body(), CreateCourseRequest.class);

    //     if (ccr == null || ccr.title ==null || ccr.description == null 
    //     || ccr.instructor==null || ccr.times==null || ccr.startDate ==null || ccr.level==null
    //     || ccr.price==null) {
    //         System.out.println(ccr);
    //         System.out.println(ccr.title);
    //         System.out.println(ccr.description);
    //         System.out.println(ccr.instructor);
    //         System.out.println(ccr.times);
    //         System.out.println(ccr.startDate);
    //         System.out.println(ccr.level);
    //         System.out.println(ccr.price);
    //         System.out.println(ccr.live_url);
    //         ctx.result(gson.toJson(new StructuredResponse(
    //                 "error", "missgin course feature", null)));
    //         return;
    //     }

    //     if (!CoursePayment.isValidUrl(ccr.paymentUrl)) {
    //         ctx.status(400).result(gson.toJson(new StructuredResponse("error", "Payment link must be a valid HTTP or HTTPS URL", null)));
    //         return;
    //     }
    //     if (ccr.paymentUrl != null) ccr.paymentUrl = ccr.paymentUrl.trim();
    //     if (ccr.thumbnail != null && (ccr.thumbnail.length() > 400000 || !ccr.thumbnail.matches("data:image/jpeg;base64,[A-Za-z0-9+/]+={0,2}"))) {
    //         ctx.status(400).result(gson.toJson(new StructuredResponse("error", "Invalid course image", null)));
    //         return;
    //     }
    //     int unitCount = ccr.unitCount == null ? 0 : ccr.unitCount;
    //     if (unitCount < 0 || unitCount > 50) {
    //         ctx.status(400).result(gson.toJson(new StructuredResponse("error", "Choose between 0 and 50 initial units.", null)));
    //         return;
    //     }
    //    int id = db.createCourse(ccr.title,ccr.description,ccr.instructor,ccr.times,ccr.startDate,
    //     ccr.level, ccr.price, ccr.live_url == null ? "" : ccr.live_url, ccr.daysOfWeek, unitCount, ccr.thumbnail, ccr.paymentUrl);
    //     if (id < 0) {
    //         ctx.status(500).result(gson.toJson(new StructuredResponse("error", "Course creation failed. Please try again.", null)));
    //         return;
    //     }

    //     ctx.result(gson.toJson(new StructuredResponse("ok", null, id)));
    // });

    app.get("/courses", ctx -> {
        ctx.status(200);
        ctx.contentType("application/json");
        ctx.result(gson.toJson(new StructuredResponse("ok", null, db.selectAllCourses())));
    });
    
    // GET /courses/{id} — single course (full unit+video tree)
    app.get("/courses/{id}", ctx -> {
        ctx.status(200);
        ctx.contentType("application/json");
        int courseId = Integer.parseInt(ctx.pathParam("id"));
        Database.CourseData course = db.selectCourse(courseId);
        ctx.result(gson.toJson(course == null
            ? new StructuredResponse("error", "course not found", null)
            : new StructuredResponse("ok", null, course)));
    });
    
    // GET /courses/enrolled/{uuid} — enrolled courses for a user
    app.get("/courses/enrolled/{uuid}", ctx -> {
        ctx.status(200);
        ctx.contentType("application/json");
        String uuid = ctx.pathParam("uuid");
        ctx.result(gson.toJson(new StructuredResponse("ok", null, db.selectEnrolledCourses(uuid))));
    });
    
    // POST /courses/{id}/enroll — enroll the current user
    app.post("/courses/{id}/enroll", ctx -> {
        ctx.status(200);
        ctx.contentType("application/json");
    
        int courseId = Integer.parseInt(ctx.pathParam("id"));
        // reuse EnrollRequest inner class (add to top of App.java — see comment above)
        EnrollRequest req = gson.fromJson(ctx.body(), EnrollRequest.class);
        if (req == null || req.user_uuid == null) {
            ctx.status(400);
            ctx.result(gson.toJson(new StructuredResponse("error", "missing user_uuid", null)));
            return;
        }
    
        Database.CourseData enrollmentCourse = db.selectCourse(courseId);
        if (enrollmentCourse == null) {
            ctx.status(404).result(gson.toJson(new StructuredResponse("error", "Course not found", null)));
            return;
        }
        if (!"Free".equals(enrollmentCourse.price)) {
            ctx.status(403).result(gson.toJson(new StructuredResponse("error", "Paid courses require payment confirmation", null)));
            return;
        }
        int result = db.enrollUser(courseId, req.user_uuid);
        if (result < 0) {
            ctx.status(500);
            ctx.result(gson.toJson(new StructuredResponse("error", "enroll failed", null)));
        } else if (result == 0) {
            ctx.result(gson.toJson(new StructuredResponse("ok", "already enrolled", null)));
        } else {
            ctx.result(gson.toJson(new StructuredResponse("ok", "enrolled", null)));
        }
    });
    
    // DELETE /courses/{id}/enroll — unenroll
    app.delete("/courses/{id}/enroll", ctx -> {
        ctx.status(200);
        ctx.contentType("application/json");
    
        int courseId = Integer.parseInt(ctx.pathParam("id"));
        EnrollRequest req = gson.fromJson(ctx.body(), EnrollRequest.class);
        if (req == null || req.user_uuid == null) {
            ctx.status(400);
            ctx.result(gson.toJson(new StructuredResponse("error", "missing user_uuid", null)));
            return;
        }
    
        int result = db.unenrollUser(courseId, req.user_uuid);
        ctx.result(gson.toJson(result <= 0
            ? new StructuredResponse("error", "unenroll failed or not enrolled", null)
            : new StructuredResponse("ok", "unenrolled", null)));
    });

        new QuizApi(db).register(app);
        new B2Api(db).register(app);
        app.start(8080);
    }  
    
}
