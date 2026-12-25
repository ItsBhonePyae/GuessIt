/*
package MainApp;
import com.resend.Resend;
import com.resend.core.exception.ResendException;
import com.resend.services.emails.model.CreateEmailOptions;
import com.resend.services.emails.model.CreateEmailResponse;

public class ResendEmailTest {

    public static void main(String[] args) throws ResendException {

        String apiKey = System.getenv("RESEND_API_KEY");

        Resend resend = new Resend(apiKey);

        CreateEmailOptions params = CreateEmailOptions.builder()
                .from("GuessIt <onboarding@resend.dev>")
                .to("doriyati019@gmail.com")
                .subject("GuessIt - Email Test")
                .html("""
                    <h2>Welcome to GuessIt!</h2>
                    <p>This is a test email from your Java application.</p>
                    <p>Your email integration is working!</p>
                    """)
                .build();

        CreateEmailResponse response = resend.emails().send(params);

        System.out.println("Email sent successfully!");
    }
}*/
