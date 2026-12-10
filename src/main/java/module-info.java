module com.example.javagroupproject {
    requires javafx.controls;
    requires javafx.fxml;
    requires javafx.web;
    requires uk.co.caprica.vlcj.javafx;
    requires javafx.graphics;
    requires uk.co.caprica.vlcj;

    requires org.controlsfx.controls;
    requires com.dlsc.formsfx;
    requires net.synedra.validatorfx;
    requires org.kordamp.ikonli.core;
    requires org.kordamp.ikonli.javafx;
    requires org.kordamp.ikonli.feather;
    requires org.kordamp.bootstrapfx.core;
    requires eu.hansolo.tilesfx;
    requires com.almasb.fxgl.all;
    requires javafx.media;
    requires com.sun.jna;
    requires java.sql;
    requires java.desktop;
    requires java.net.http;
    requires jdk.httpserver;
    requires atlantafx.base;
    requires animatefx;
    requires java.keyring;
    requires com.sun.jna.platform;
    requires java.management;
    requires java.prefs;
    requires jbcrypt;
    requires jakarta.mail;
    requires mysql.connector.j;

    opens com.example.javagroupproject to javafx.graphics, javafx.fxml;
    exports com.example.javagroupproject;
    opens Controller to javafx.graphics, javafx.fxml;
    opens local_test_files to javafx.graphics, javafx.fxml;
    opens local_test_files.Login_Test to javafx.graphics, javafx.fxml;
    opens MainApp to javafx.graphics;
    opens MainApp.app to javafx.graphics;
    opens MainApp.controller to javafx.graphics, javafx.fxml;
    opens MainApp.admin.controller to javafx.fxml;

    opens local_test_files.Admin_Test.app to javafx.graphics;
    opens local_test_files.Admin_Test.controller to javafx.graphics, javafx.fxml;
    opens com.guessit.actualapp to javafx.graphics;
    opens com.guessit.actualapp.test_controller to javafx.graphics, javafx.fxml;
    opens com.guessit.actualapp.view to javafx.fxml;

}

