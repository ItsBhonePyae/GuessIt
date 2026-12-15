package local_test_files.Login_Test;

import jakarta.mail.*;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;

import java.util.Properties;

public class EmailSender {
    private static String email= EmailConfig.getEmail();
    private static String appPassword= EmailConfig.getAppPassword();
    private static String from=email;
    private boolean flag=false;

    public boolean sendOTPEmail(String to, String otp){


        // .formatted(otp) below is a format call, so a literal percent sign in the
        // template must be escaped as %% (otherwise it throws
        // UnknownFormatConversionException: Conversion = '"').
        String html= """
        <html>
        <head>
            <meta charset="UTF-8">
        </head>
        <body style="margin:0; padding:30px 10px;
                     background-color:#F3F4F8;
                     font-family:Arial,sans-serif;">
        
        <table width="100%%" cellpadding="0" cellspacing="0"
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
                        Verify your email
                    </h1>
        
                    <p style="font-size:15px;
                              line-height:1.7;
                              color:#666666;">
                        Thanks for joining GuessIt!
                        Use the verification code below
                        to complete your registration.
                    </p>
        
                    <div style="margin:30px 0;
                                padding:20px;
                                background-color:#F5F4FF;
                                border-radius:12px;">
        
                        <p style="margin:0 0 12px;
                                  color:#777777;
                                  font-size:13px;">
                            YOUR VERIFICATION CODE
                        </p>
        
                        <h1 style="margin:0;
                                   color:#6C63FF;
                                   font-size:36px;
                                   letter-spacing:8px;">
                            %s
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
                    """.formatted(otp);


        Properties props = new Properties();
        {
            props.put("mail.smtp.auth", "true");
            props.put("mail.smtp.starttls.enable", "true");
            props.put("mail.smtp.host", "smtp.gmail.com");
            props.put("mail.smtp.port", "587");
        }

        Session session = Session.getInstance(props, new Authenticator() {
            protected PasswordAuthentication getPasswordAuthentication() {
                return new PasswordAuthentication(email, appPassword);
            }
        });

            Message message = new MimeMessage(session);{
                try {
                    message.setFrom(new InternetAddress(from));
                    message.setRecipients(Message.RecipientType.TO,
                            InternetAddress.parse(to));
                    message.setSubject("Test Email from Java");
                    message.setContent(html, "text/html; charset=UTF-8");
                    Transport.send(message);
                    flag=true;

                } catch (MessagingException e) {
                    throw new RuntimeException(e);
                }
                return flag;
        }
    }




}
