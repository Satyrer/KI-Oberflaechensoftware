package kioberflaeche.controller;

import javafx.application.Platform;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.layout.VBox;
import kioberflaeche.agent.AgentJson;
import kioberflaeche.media.ImageCatalogPlanner;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.*;

/** JavaFX model selection through the real Python recipe. Only synthetic pixels and temporary run folders. */
public class ImageCatalogChoiceRegression {
    static FXMLLoader loader;
    static ImageCatalogController controller;
    static Path audit, geometry, output;
    static void check(boolean ok,String description) {
        if (!ok) throw new AssertionError(description);
    }
    static <T> T fx(Callable<T> f) throws Exception {
        FutureTask<T> task=new FutureTask<>(f);Platform.runLater(task);return task.get(15,TimeUnit.SECONDS);
    }
    static <T> T node(String id,Class<T> type) { return type.cast(loader.getNamespace().get(id)); }
    static CheckBox consent() { return node("adultReview",CheckBox.class); }
    @SuppressWarnings("unchecked")
    static void model(ImageCatalogPlanner.Model m) { ((ComboBox<ImageCatalogPlanner.Model>)node("imageModel",ComboBox.class)).setValue(m); }
    static void prepare(String id,ImageCatalogPlanner.Model m,boolean approved,boolean changeFile) throws Exception {
        fx(()-> {
            controller.selectGeometry(geometry);
            node("seriesId",TextField.class).setText(id);
            model(m);
            if (approved) consent().setSelected(true);
            if (changeFile) Files.writeString(geometry,"\n",StandardOpenOption.APPEND);
            node("prepareButton",Button.class).fire();return null;
        });
        long deadline=System.nanoTime()+TimeUnit.SECONDS.toNanos(35);
        String msg="";
        do {
            msg=fx(()->node("form",VBox.class).isDisabled() ? "" : node("prepareStatus",Label.class).getText());
            if (!msg.isEmpty()) break;
            Thread.sleep(100);
        } while (System.nanoTime()<deadline);
        if (changeFile) {
            check(!Files.exists(output.resolve(id)) && msg.contains("verändert"),"changed geometry must not publish approved job: "+msg);
            return;
        }
        check(Files.exists(output.resolve(id).resolve("run/catalog-results.html")),"ready package missing: "+msg);
        Map<?,?> plan=(Map<?,?>)AgentJson.parse(Files.readString(output.resolve(id).resolve("run/input-plan.json")));
        Map<?,?> choice=(Map<?,?>)plan.get("model_choice");
        check(choice.get("scope").equals(approved?"adult_visible_only":"general_only"),"scope");
        check(choice.get("geometry_sha256").equals(ImageCatalogPlanner.inspect(geometry).hash()),"geometry hash");
        check(((Number)plan.get("max_model_calls")).intValue()==(approved?6:4),"permitted questions");
        check(fx(()->!consent().isSelected()),"next job must reset approval");
    }
    public static void main(String[] args) throws Exception {
        audit=Path.of(args[0]).toAbsolutePath();Files.createDirectories(audit);
        Path sandbox=Files.createTempDirectory(audit,"bildplaner-");output=sandbox.resolve("vorbereitet");
        BufferedImage picture=new BufferedImage(128,192,BufferedImage.TYPE_INT_RGB);
        Path image=sandbox.resolve("synthetic.png");ImageIO.write(picture,"png",image.toFile());
        String hash=HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(image)));
        String regions="""
          [{"region_id":"detail-a","entity_type":"detail_region","parent_observation_id":"obs-1","box":[20,20,80,80],"target":"chest","view":"detail"},
           {"region_id":"detail-b","entity_type":"detail_region","parent_observation_id":"obs-1","box":[35,110,85,155],"target":"external_genital_region","view":"detail"}]
          """;
        geometry=sandbox.resolve("geometrie.json");
        Files.writeString(geometry,"""
            {"sources":[{"source_id":"synthetic","image":"synthetic.png","sha256":"%s","dimensions":[128,192],
            "figures":[{"figure_id":"figur-1","observation_id":"obs-1","entity_type":"figure_observation","box":[0,0,128,192],
            "origin":"operator_selected_unreviewed","regions":%s}]}]}
            """.formatted(hash,regions),StandardCharsets.UTF_8);
        Platform.startup(()->{});
        try {
            fx(()->{
                loader=new FXMLLoader(ImageCatalogChoiceRegression.class.getResource("/fxml/image_catalog_tab.fxml"));
                loader.setControllerFactory(type -> {
                    if (type == ImageCatalogController.class) return new ImageCatalogController(output);
                    try { return type.getDeclaredConstructor().newInstance(); }
                    catch (ReflectiveOperationException error) { throw new IllegalStateException(error); }
                });
                Parent root=loader.load();controller=loader.getController();
                var scene=new Scene(root,760,630);
                scene.getStylesheets().add(ImageCatalogChoiceRegression.class.getResource("/css/chat.css").toExternalForm());
                controller.selectGeometry(geometry);
                model(ImageCatalogPlanner.Model.JOY);
                check(node("joyOptions",VBox.class).isVisible(),"notice visible on selection");
                check(node("joyNotice",Label.class).getText().equals("Dieses Modell ist für freizügigere Bilder gedacht, auch ein etwaiger sichtbarer Intimbereich wird dabei erfasst und ausgewertet."),"exact requested notice");
                check(!consent().isSelected(),"no preselection");
                consent().setSelected(true);model(ImageCatalogPlanner.Model.QWEN);model(ImageCatalogPlanner.Model.JOY);
                check(!consent().isSelected(),"model change invalidates approval");
                consent().setSelected(true);node("seriesId",TextField.class).setText("neu");
                check(!consent().isSelected(),"new job invalidates approval");
                consent().setSelected(true);controller.selectGeometry(geometry);
                check(!consent().isSelected(),"reselection invalidates approval");
                root.applyCss();root.layout();
                var snapshot=root.snapshot(null,null); int w=(int)snapshot.getWidth(),h=(int)snapshot.getHeight();
                var screen=new BufferedImage(w,h,BufferedImage.TYPE_INT_ARGB);
                for(int y=0;y<h;y++)for(int x=0;x<w;x++)screen.setRGB(x,y,snapshot.getPixelReader().getArgb(x,y));
                ImageIO.write(screen,"png",audit.resolve("bildkatalog-modellwahl.png").toFile());
                return null;
            });
            prepare("joy-bild-geaendert",ImageCatalogPlanner.Model.JOY,true,true);
            prepare("joy-allgemein",ImageCatalogPlanner.Model.JOY,false,false);
            prepare("qwen-allgemein",ImageCatalogPlanner.Model.QWEN,false,false);
            prepare("joy-sichtbar-ab18",ImageCatalogPlanner.Model.JOY,true,false);
            System.out.println("PASS: Modellwahl, Auftrags-/Dateibindung, exakter Hinweis und drei real vorbereitete und verifizierte synthetische Aufträge ohne Modellaufruf.");
            System.out.println("PORTABLE_SAMPLE="+output.resolve("joy-sichtbar-ab18/run"));
        } finally { Platform.exit(); }
    }
}
