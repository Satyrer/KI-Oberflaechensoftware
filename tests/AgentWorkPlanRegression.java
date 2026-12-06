import javafx.application.Platform;
import javafx.fxml.FXMLLoader;
import javafx.scene.*;
import javafx.scene.control.*;
import kioberflaeche.agent.*;
import kioberflaeche.controller.AgentPaneController;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;

public class AgentWorkPlanRegression extends AgentUiRegression {
    public static void main(String[] args) throws Exception {
        Path audit=Path.of(args[0]);Files.createDirectories(audit);
        CountDownLatch ready=new CountDownLatch(1);Platform.startup(ready::countDown);ready.await();
        try(AgentFixture fixture=new AgentFixture()) {
            var client=new AgentClient(fixture.base(),AgentFixture.TOKEN);
            check(!client.projects().getFirst().supportsOmpSteps(),"old server hides planning");
            var oldBody=AgentClient.startBody(fixture.request());
            check(!oldBody.containsKey("workPlan") && !oldBody.containsKey("stepTransport"),"default body is unchanged");
            fixture.projectCapabilities=Map.of("workPlanProfile",AgentClient.OMP_WORK_PLAN);
            fixture.projectQualityProfile="";
            check(!client.projects().getFirst().supportsOmpSteps(),"unrelated project cannot advertise OMP");
            fixture.projectQualityProfile="omp01-v1";
            check(client.projects().getFirst().supportsOmpSteps(),"advertised OMP profile recognized");
            fixture.status="exhausted";fixture.phaseOverride="work_step_stopped";
            fixture.workPlan=Map.of("policy","bounded","steps",List.of(
                Map.of("id","syntax","kind","fix","needs",List.of(),"status","passed","requestId","b".repeat(32)),
                Map.of("id","verify","kind","verify","needs",List.of("syntax"),"status","pending")));
            fixture.stopReason=Map.of("reason","model_time","source_code","budget_exhausted","limits",List.of("model_time"));
            FXMLLoader loader=new FXMLLoader(AgentWorkPlanRegression.class.getResource("/fxml/agent_tab.fxml"));
            AtomicReference<Parent> root=new AtomicReference<>();
            fx(()->{root.set(loader.load());new Scene(root.get(),920,780);root.get().getStylesheets().add(AgentWorkPlanRegression.class.getResource("/css/chat.css").toExternalForm());
                ((AgentPaneController)loader.getController()).configure(fixture.base());
                CheckBox opt=field(loader,"useOmpSteps");check(!opt.isVisible() && !opt.isSelected(),"hidden by default");
                AgentWorkPlanRegression.<PasswordField>field(loader,"projectToken").setText(AgentFixture.TOKEN);click(loader,"connectButton");});
            waitFor(()->AgentWorkPlanRegression.<CheckBox>field(loader,"useOmpSteps").isVisible());
            fx(()->{CheckBox opt=field(loader,"useOmpSteps");check(!opt.isSelected(),"capability does not opt in");
                opt.fire();AgentWorkPlanRegression.<TextArea>field(loader,"taskText").setText("Prüfe die isolierte OMP-Testaufgabe.");
                click(loader,"startButton");});
            waitFor(()->AgentWorkPlanRegression.<TextArea>field(loader,"workPlanDetails").isVisible());
            Map<String,Object> body=kioberflaeche.util.SimpleJson.asObject(kioberflaeche.util.SimpleJson.parse(fixture.submitted.getFirst()));
            check(AgentClient.OMP_WORK_PLAN.equals(body.get("workPlan")) && "legacy-fifo-v1".equals(body.get("stepTransport")),"opted-in request contains exact plan and transport");
            fx(()->{String details=AgentWorkPlanRegression.<TextArea>field(loader,"workPlanDetails").getText();
                check(details.contains("syntax") && details.contains("benötigt syntax") && details.contains("b".repeat(32)),"status shows ids, needs and request");
                check(details.contains("Stoppgrund: model_time") && details.contains("budget_exhausted"),"status shows stop evidence");
                check(details.equals(AgentWorkPlanRegression.<TextArea>field(loader,"reviewPlanDetails").getText()),"review tab shows the same bound steps");
                AgentWorkPlanRegression.<TabPane>field(loader,"agentSections").getSelectionModel().select(1);
                shot(root.get(),920,780,audit.resolve("agent-work-plan-status.png"));click(loader,"disconnectButton");
                check(!AgentWorkPlanRegression.<TextArea>field(loader,"workPlanDetails").isVisible() && !AgentWorkPlanRegression.<CheckBox>field(loader,"useOmpSteps").isSelected(),"disconnect clears old plan and selection");});
            System.out.println("PASS: "+checks+" work-plan protocol/UI checks; synthetic server only.");
        } finally{Platform.exit();}
    }
}
