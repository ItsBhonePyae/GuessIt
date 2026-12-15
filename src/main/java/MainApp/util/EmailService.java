package MainApp.util;

import jakarta.mail.Authenticator;
import jakarta.mail.Message;
import jakarta.mail.PasswordAuthentication;
import jakarta.mail.Session;
import jakarta.mail.Transport;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;

import java.io.IOException;
import java.io.InputStream;
import java.util.Properties;

/** SMTP delivery for account verification and security codes. */
public final class EmailService {
    private EmailService() {
    }

    public static void sendOtp(String recipient, String purpose, String code)
            throws Exception {
        Properties config = loadConfig();
        String username = setting(config, "GUESSIT_MAIL_EMAIL", "email");
        String password = setting(config, "GUESSIT_MAIL_APP_PASSWORD", "app.password");
        String host = setting(config, "GUESSIT_MAIL_HOST", "smtp.host", "smtp.gmail.com");
        String port = setting(config, "GUESSIT_MAIL_PORT", "smtp.port", "587");
        if (username.isBlank() || password.isBlank()) {
            throw new IllegalStateException(
                    "Email is not configured. Set GUESSIT_MAIL_EMAIL and "
                            + "GUESSIT_MAIL_APP_PASSWORD or configure email.properties.");
        }

        Properties mail = new Properties();
        mail.put("mail.smtp.auth", "true");
        mail.put("mail.smtp.starttls.enable", "true");
        mail.put("mail.smtp.host", host);
        mail.put("mail.smtp.port", port);
        mail.put("mail.smtp.connectiontimeout", "10000");
        mail.put("mail.smtp.timeout", "10000");
        mail.put("mail.smtp.writetimeout", "10000");

        Session session = Session.getInstance(mail, new Authenticator() {
            @Override
            protected PasswordAuthentication getPasswordAuthentication() {
                return new PasswordAuthentication(username, password);
            }
        });

        MimeMessage message = new MimeMessage(session);
        message.setFrom(new InternetAddress(username));
        message.setRecipients(Message.RecipientType.TO, InternetAddress.parse(recipient, true));
        message.setSubject(subjectFor(purpose), "UTF-8");
        message.setContent(htmlFor(purpose, code), "text/html; charset=UTF-8");
        Transport.send(message);
    }

    static String htmlFor(String purpose, String code) {
        String title;
        String description;
        String codeLabel;
        switch (purpose) {
            case "email_verify" -> {
                title = "Verify your email";
                description = "Thanks for joining GuessIt! Use the verification code below "
                        + "to complete your registration.";
                codeLabel = "YOUR VERIFICATION CODE";
            }
            case "password_reset" -> {
                title = "Reset your password";
                description = "Use the code below to reset your GuessIt password.";
                codeLabel = "YOUR PASSWORD RESET CODE";
            }
            case "two_factor" -> {
                title = "Verify it's you";
                description = "Use the sign-in code below to complete your GuessIt login.";
                codeLabel = "YOUR SIGN-IN CODE";
            }
            default -> throw new IllegalArgumentException("Unsupported verification purpose.");
        }

        return """
                <html>
                <head>
                    <meta charset="UTF-8">
                </head>
                <body style="margin:0; padding:30px 10px;
                             background-color:#F3F4F8;
                             font-family:Arial,sans-serif;">
                
                <table width="100%" cellpadding="0" cellspacing="0"
                       style="max-width:480px; margin:auto;
                              background-color:#FFFFFF;
                              border-radius:16px;">
                
                    <tr>
                        <td style="padding:35px 30px;
                                   text-align:center;">
                
                            <h2 style="color:#6C63FF;
                                       margin:0 0 25px;">
                                GuessIt
                            </h2>
                
                            <h1 style="font-size:24px;
                                       color:#222222;">
                                {{TITLE}}
                            </h1>
                
                            <p style="font-size:15px;
                                      line-height:1.7;
                                      color:#666666;">
                                {{DESCRIPTION}}
                            </p>
                
                            <div style="margin:30px 0;
                                        padding:20px;
                                        background-color:#F5F4FF;
                                        border-radius:12px;">
                
                                <p style="margin:0 0 12px;
                                          color:#777777;
                                          font-size:13px;">
                                    {{CODE_LABEL}}
                                </p>
                
                                <h1 style="margin:0;
                                           color:#6C63FF;
                                           font-size:36px;
                                           letter-spacing:8px;">
                                    {{CODE}}
                                </h1>
                            </div>
                
                            <p style="color:#777777;
                                      font-size:14px;
                                      line-height:1.6;">
                                This code expires in 5 minutes.
                                Please do not share it with anyone.
                            </p>
                
                            <hr style="border:none;
                                       border-top:1px solid #EEEEEE;
                                       margin:30px 0;">
                
                            <p style="font-size:12px;
                                      color:#999999;
                                      line-height:1.6;">
                                If you did not request this code,
                                you can safely ignore this email.
                            </p>
                
                            <p style="font-size:12px;
                                      color:#AAAAAA;
                                      margin-top:25px;">
                                © 2026 GuessIt
                            </p>
                
                        </td>
                    </tr>
                </table>
                
                </body>
                </html>
                """
                .replace("{{TITLE}}", title)
                .replace("{{DESCRIPTION}}", description)
                .replace("{{CODE_LABEL}}", codeLabel)
                .replace("{{CODE}}", code);
    }

    private static String subjectFor(String purpose) {
        return switch (purpose) {
            case "email_verify" -> "Verify your GuessIt email";
            case "password_reset" -> "Your GuessIt password reset code";
            case "two_factor" -> "Your GuessIt sign-in code";
            default -> throw new IllegalArgumentException("Unsupported verification purpose.");
        };
    }

    private static Properties loadConfig() throws IOException {
        Properties properties = new Properties();
        try (InputStream input = EmailService.class.getResourceAsStream("/email.properties")) {
            if (input != null) {
                properties.load(input);
            }
        }
        return properties;
    }

    private static String setting(Properties config, String environmentKey,
                                   String propertyKey) {
        return setting(config, environmentKey, propertyKey, "");
    }

    private static String setting(Properties config, String environmentKey,
                                   String propertyKey, String fallback) {
        String value = System.getenv(environmentKey);
        if (value == null || value.isBlank()) {
            value = System.getProperty("guessit." + propertyKey);
        }
        if (value == null || value.isBlank()) {
            value = config.getProperty(propertyKey);
        }
        return value == null || value.isBlank() ? fallback : value.trim();
    }
}
