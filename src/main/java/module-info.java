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
    requires com.fasterxml.jackson.databind;

    opens MainApp to javafx.graphics;
    opens MainApp.app to javafx.graphics;
    opens MainApp.controller to javafx.graphics, javafx.fxml;
    opens MainApp.admin.controller to javafx.fxml;
}

