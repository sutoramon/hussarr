package app.hussarr.net

import java.io.IOException

/** Every failure a client can report. The UI maps these to translated messages. */
sealed class ApiException(message: String, cause: Throwable? = null) : IOException(message, cause) {
    class InvalidUrl : ApiException("Invalid server URL")
    class Unauthorized : ApiException("Credentials rejected")
    /** The key works, but is not allowed to do this. */
    class Forbidden : ApiException("Not permitted")
    class UntrustedCertificate(cause: Throwable) : ApiException("Certificate not trusted", cause)
    class Timeout(cause: Throwable) : ApiException("Request timed out", cause)
    class Unreachable(cause: Throwable) : ApiException("Server unreachable", cause)
    class Redirected(val location: String) : ApiException("Redirected to $location")
    /** The server understood the request but did not take it, without saying why. */
    class Rejected : ApiException("Rejected")
    /** The server has this only in a paid edition. */
    class NotOffered : ApiException("Not offered")
    class Http(val code: Int) : ApiException("HTTP $code")
    class BadResponse(cause: Throwable? = null) : ApiException("Unexpected response", cause)

    /** The server answered with its own explanation. */
    class Server(val detail: String) : ApiException(detail)
}
