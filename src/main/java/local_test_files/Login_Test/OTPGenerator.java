package local_test_files.Login_Test;

import java.security.SecureRandom;

public class OTPGenerator {
    public static final  String OTP_numbers="0123456789";
    public static final int OTP_size=6;

    public static String generateOTP(){
        StringBuilder OTP= new StringBuilder(OTP_size);
        SecureRandom random=new SecureRandom();

        for(int i=0; i<OTP_size; i++){
            OTP.append(OTP_numbers.charAt(random.nextInt(OTP_numbers.length())));
        }
        return OTP.toString();
    }

    public static void main(String[]args){
        String otp=generateOTP();
        System.out.println(otp);
    }


}
