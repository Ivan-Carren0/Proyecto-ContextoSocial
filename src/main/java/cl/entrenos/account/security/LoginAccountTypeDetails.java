package cl.entrenos.account.security;

import org.springframework.security.web.authentication.WebAuthenticationDetails;

import jakarta.servlet.http.HttpServletRequest;

public class LoginAccountTypeDetails extends WebAuthenticationDetails {

    private final String accountType;

    public LoginAccountTypeDetails(HttpServletRequest request) {
        super(request);
        String submittedType = request.getParameter("accountType");
        this.accountType = "ORGANIZATION".equals(submittedType) ? "ORGANIZATION" : "PERSON";
    }

    public String getAccountType() {
        return accountType;
    }
}
