import javafx.application.Platform;
import javafx.fxml.FXMLLoader;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.layout.VBox;
import kioberflaeche.agent.AgentClient;
import kioberflaeche.agent.AgentJson;
import kioberflaeche.controller.AgentPaneController;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.CountDownLatch;
import java.util.function.Function;
import java.io.*;
import java.util.zip.*;

public class DevelopmentUiRegression extends AgentUiRegression {
    static void route(AgentFixture service, String suffix, Function<Map<?,?>,Object> responder) {
        service.server.createContext("/webhook/schreib-ai/agent" + suffix, exchange -> {
            try (exchange) {
                String text = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
                if (!("Bearer " + AgentFixture.TOKEN).equals(exchange.getRequestHeaders().getFirst("Authorization"))) {
                    exchange.sendResponseHeaders(403, -1); return;
                }
                Object result = responder.apply(text.isEmpty() ? Map.of() : (Map<?,?>)AgentJson.parse(text));
                byte[] bytes = AgentJson.encode(result).getBytes(StandardCharsets.UTF_8);
                int code = result instanceof Map<?,?> row && row.get("proposal") instanceof Map<?,?> proposal
                        && "queued".equals(proposal.get("state")) ? 202 : 200;
                exchange.sendResponseHeaders(code, bytes.length);
                exchange.getResponseBody().write(bytes);
            }
        });
    }

    public static void main(String[] args) throws Exception {
        CountDownLatch ready = new CountDownLatch(1); Platform.startup(ready::countDown); ready.await();
        try (AgentFixture fixture = new AgentFixture()) {
            fixture.projectCapabilities = Map.of("developmentModes", List.of("extend","module","application"), "apply", true, "reviewedDocumentSearch", true);
            fixture.status = "awaiting_review"; fixture.developmentMode = "module";
            var criterion = Map.of("id",1,"requirement","Eingabe verdoppeln","examples",1,"domainAcceptance","operator_review");
            var report = Map.of("jobId",AgentFixture.ID,"reviewId",AgentFixture.REVIEW,"mode","module",
                    "diffSha256",AgentClient.sha256(AgentFixture.DIFF.getBytes(StandardCharsets.UTF_8)),
                    "requirementSha256","d".repeat(64),"acceptance",List.of(criterion),"approvalGranted",false);
            fixture.developmentAcceptance = report;
            var proposalId = "1".repeat(32);
            var pending = Map.of("proposalId",proposalId,"gatewayRequestId",proposalId,"origin","model_proposal",
                    "state","queued","task","Zahlen verdoppeln","modelSelection","auto");
            var proposed = new LinkedHashMap<String,Object>(pending);
            proposed.put("state","draft");
            proposed.put("requirements",List.of(Map.of("criterion","Eingabe verdoppeln","sourceQuote","verdoppeln",
                    "sourceQuotes",List.of("verdoppeln","Zahlen"))));
            proposed.put("development",Map.of("mode","module","requirements",List.of("Eingabe verdoppeln"),"decisions",List.of(),
                    "openQuestions",List.of(),"name","verdoppeln","cases",List.of(Map.of("requirement",1,"input",3,"expected",6))));
            route(fixture, "/requirements/propose", body -> Map.of("ok",true,"proposal",pending));
            route(fixture, "/requirements/proposals/" + proposalId, body -> Map.of("ok",true,"proposal",proposed));
            ByteArrayOutputStream binary = new ByteArrayOutputStream();
            try (ZipOutputStream zip = new ZipOutputStream(binary)) {
                zip.putNextEntry(new ZipEntry("ACCEPTANCE.json")); zip.write(AgentJson.encode(report).getBytes(StandardCharsets.UTF_8)); zip.closeEntry();
            }
            route(fixture, "/requirements", request -> Map.of("ok", true, "ready",
                    List.of().equals(((Map<?,?>)request.get("development")).get("openQuestions"))));
            route(fixture, "/improvements", request -> Map.of("ok", true,"findings",List.of(
                    Map.of("reason","compilation_failed","count",2,"latestJobId","f".repeat(32)))));
            var ref = Map.of("context_id","e".repeat(32),"revision",2,"sha256","8".repeat(64));
            var hit = Map.of("reference",ref,"documentId","7".repeat(32),"page",2,"view","native");
            route(fixture,"/context/search",request -> Map.of("ok",true,
                    "documentReferences",request.get("query").equals("unbound") ? List.of() : List.of(ref),"hits",List.of(hit)));
            route(fixture, "/jobs/" + AgentFixture.ID + "/delivery", request -> Map.of("ok",true,"acceptance",report,
                    "package",Map.of("sha256",fixture.fault.equals("zip-hash") ? "0".repeat(64) : AgentClient.sha256(binary.toByteArray()),
                            "base64",Base64.getEncoder().encodeToString(binary.toByteArray()),"filename","verdoppeln-0.1.0.zip")));
            var loader = new FXMLLoader(DevelopmentUiRegression.class.getResource("/fxml/agent_tab.fxml"));
            fx(() -> {
                new Scene(loader.load(), 920, 760);
                ((AgentPaneController)loader.getController()).configure(fixture.base());
                ((PasswordField)field(loader,"projectToken")).setText(AgentFixture.TOKEN);
                click(loader,"connectButton");
            });
            waitFor(() -> ((ComboBox<?>)field(loader,"agentProjectCombo")).getValue() != null);
            TitledPane form = field(loader,"development");
            VBox controls = (VBox)form.getContent();
            ComboBox<?> modes = (ComboBox<?>) controls.lookup("#mode");
            fx(() -> {
                check(modes.getItems().size()==4,"available modes match capabilities");
                ((TextArea)field(loader,"taskText")).setText("Zahlen verdoppeln");
                ((Button)controls.lookup("#proposeButton")).fire();
            });
            waitFor(() -> !((Button)controls.lookup("#useProposalButton")).isDisabled());
            fx(() -> {
                check(fixture.starts.get()==0 && modes.getSelectionModel().getSelectedIndex()==0,"proposal review leaves start and form untouched");
                check(((TextArea)controls.lookup("#proposalText")).getText().contains("„Zahlen“"),"input source is visible in the proposal");
                ((Button)controls.lookup("#useProposalButton")).fire();
                check(modes.getSelectionModel().getSelectedIndex()==2 && ((TextArea)controls.lookup("#requirements")).getText().equals("Eingabe verdoppeln"),"source-bound proposed contract explicitly transferred into editable form");
                ((TextArea)controls.lookup("#questions")).setText("Welche Eingaben sind zulässig?");
                ((Button)controls.lookup("#previewButton")).fire();
            });
            waitFor(() -> ((Label)controls.lookup("#previewResult")).getText().contains("offenen Fragen"));
            fx(() -> {
                click(loader,"startButton");
                check(fixture.starts.get()==0,"open questions block submission");
                ((TextArea)controls.lookup("#questions")).clear();
                ((Button)controls.lookup("#previewButton")).fire();
            });
            waitFor(() -> ((Label)controls.lookup("#previewResult")).getText().contains("Anforderungen geprüft"));
            fx(() -> {
                modes.getSelectionModel().select(3);
                ((ComboBox<?>)controls.lookup("#applicationProfile")).getSelectionModel().select(1);
                click(loader,"queueAddButton");
            });
            waitFor(() -> fixture.queueAdds.get()==1 && !((Button)field(loader,"queueAddButton")).isDisabled());
            Map<?,?> application = (Map<?,?>)((Map<?,?>)AgentJson.parse(fixture.queueBodies.getFirst())).get("development");
            check("application".equals(application.get("mode")) && "local-web".equals(application.get("applicationProfile")), "mode C queues local web application with acceptance cases");
            fx(() -> {
                modes.getSelectionModel().select(1);
                ((TextField)field(loader,"documentQuery")).setText("Beispiel");
                click(loader,"searchDocumentsButton");
            });
            waitFor(() -> !((Button)field(loader,"useDocumentButton")).isDisabled());
            fx(() -> {
                check(((TextArea)field(loader,"documentReferences")).getText().isBlank(),"search does not silently bind documents");
                click(loader,"useDocumentButton"); click(loader,"useDocumentButton");
                check(((TextArea)field(loader,"documentReferences")).getText().lines().count()==1,"duplicate context blocked");
                click(loader,"queueAddButton");
            });
            waitFor(() -> fixture.queueAdds.get()==2 && !((Button)field(loader,"queueAddButton")).isDisabled());
            Map<?,?> extension = (Map<?,?>)((Map<?,?>)AgentJson.parse(fixture.queueBodies.getLast())).get("development");
            check("extend".equals(extension.get("mode")) && !extension.containsKey("cases") && !extension.containsKey("name"), "mode A omits external project fields");
            check(((List<?>)((Map<?,?>)AgentJson.parse(fixture.queueBodies.getLast())).get("documentReferences")).size()==1, "queue includes selected released context");
            fx(() -> { modes.getSelectionModel().select(2); click(loader,"startButton"); });
            waitFor(() -> !((Button)field(loader,"reviewButton")).isDisabled());
            Map<?,?> sent = (Map<?,?>)AgentJson.parse(fixture.submitted.getFirst());
            Map<?,?> development = (Map<?,?>)sent.get("development");
            check(development.get("mode").equals("module") && ((List<?>)development.get("cases")).size()==1, "normal start body includes examples");
            check(((List<?>)sent.get("documentReferences")).isEmpty(), "external workspace excludes prior project references");
            fx(() -> click(loader,"reviewButton"));
            waitFor(() -> !((Button)field(loader,"loadDeliveryButton")).isDisabled());
            fx(() -> click(loader,"loadDeliveryButton"));
            waitFor(() -> !((Button)field(loader,"saveDeliveryButton")).isDisabled());
            fx(() -> {
                check(((TextArea)field(loader,"deliveryText")).getText().contains("verdoppeln-0.1.0.zip"),"verified delivery visible");
                ((CheckBox)field(loader,"reviewedCheck")).setSelected(true);
                ((TextField)field(loader,"confirmationInput")).setText("APPROVE "+AgentFixture.REVIEW);
                ((PasswordField)field(loader,"operatorToken")).setText(AgentFixture.OPERATOR);
                ((TextField)field(loader,"operatorName")).setText("Test");
                check(((Button)field(loader,"applyButton")).isDisabled(),"operator must accept each criterion");
                VBox checksBox = field(loader,"criterionChecks");
                ((CheckBox)checksBox.getChildren().getFirst()).setSelected(true);
                check(!((Button)field(loader,"applyButton")).isDisabled(),"operator can approve a reviewed criterion");
            });
            AgentClient client = new AgentClient(fixture.base(), AgentFixture.TOKEN);
            var submitted = client.propose("Zahlen verdoppeln","choice-test","auto","auto");
            proposed.put("state","needs_clarification");
            proposed.put("openQuestions",List.of("Welche Zahlen?"));
            proposed.put("openChoices",List.of(Map.of("source","Zahlen","question","Welche Zahlen?",
                    "alternatives",List.of("Ganze Zahlen","Dezimalzahlen"))));
            var unclear = client.observe(submitted);
            check(unclear.development().isEmpty() && unclear.summary().contains("Dezimalzahlen"),
                    "clarification offers choices without a transferable contract");
            proposed.put("requirements",List.of(Map.of("criterion","Eingabe verdoppeln","sourceQuote","verdoppeln",
                    "sourceQuotes",List.of("kein Originalzitat"))));
            try { client.observe(submitted); throw new AssertionError("invalid secondary source accepted"); }
            catch(IOException expected) { check(true,"secondary source must be present in the original task"); }
            try { client.searchDocuments("unbound"); throw new AssertionError("unbound search hit accepted"); }
            catch(IOException expected) { check(true,"search hits must match returned release references"); }
            var review = client.review(AgentFixture.ID);
            check(client.improvements().getFirst().latestJobId().equals("f".repeat(32)),"project improvement reference");
            check(Arrays.equals(client.delivery(review).content(),binary.toByteArray()),"download bytes and hash agree");
            fixture.fault="zip-hash";
            try { client.delivery(review); throw new AssertionError("incorrect ZIP hash accepted"); }
            catch(IOException expected) { check(true,"incorrect ZIP hash blocked"); }
            fixture.fault="";
            try { client.apply(review, AgentFixture.OPERATOR,"Test","APPROVE "+AgentFixture.REVIEW,List.of()); throw new AssertionError("empty acceptance"); }
            catch(IOException expected) { check(fixture.applies.get()==0,"no request for incomplete criteria"); }
            client.apply(review,AgentFixture.OPERATOR,"Test","APPROVE "+AgentFixture.REVIEW,List.of(1));
            Map<?,?> applied = (Map<?,?>)AgentJson.parse(fixture.appliedBody);
            check(((Map<?,?>)applied.get("requirementAcceptance")).get("requirementSha256").equals("d".repeat(64)),"acceptance hash bound to review");
            var approved = new LinkedHashMap<String,Object>(report);
            approved.put("approvalGranted", true);
            var approvedRow = new LinkedHashMap<String,Object>(criterion);
            approvedRow.put("domainAcceptance", "accepted_by_operator");
            approved.put("acceptance", List.of(approvedRow));
            fixture.developmentAcceptance = approved;
            check(client.review(AgentFixture.ID).acceptance().criteria().size() == 1, "review after successful operator acceptance remains readable");
            fx(() -> ((AgentPaneController)loader.getController()).disconnect());
            System.out.println("PASS: " + checks + " development UI/protocol checks with isolated loopback server");
        } finally { Platform.exit(); }
    }
}
