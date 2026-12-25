import dev.maxrave.pipepipe.extractor.NewPipe;
import dev.maxrave.pipepipe.extractor.downloader.CancellableCall;
import dev.maxrave.pipepipe.extractor.downloader.Downloader;
import dev.maxrave.pipepipe.extractor.downloader.Request;
import dev.maxrave.pipepipe.extractor.downloader.Response;
import dev.maxrave.pipepipe.extractor.localization.ContentCountry;
import dev.maxrave.pipepipe.extractor.localization.Localization;
import javax.net.ssl.HostnameVerifier;
import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSocketFactory;

/** Offline regression: extractor initialization must not alter any process-global TLS defaults. */
public final class PipePipeTlsTest {
    private static int checks;
    private static void check(boolean ok, String label) {
        if (!ok) throw new AssertionError(label);
        checks++;
    }

    private static void unchanged(HostnameVerifier verifier, SSLSocketFactory factory, SSLContext context)
        throws Exception {
        check(HttpsURLConnection.getDefaultHostnameVerifier() == verifier, "default hostname verifier was changed");
        check(HttpsURLConnection.getDefaultSSLSocketFactory() == factory, "default SSL socket factory was changed");
        check(SSLContext.getDefault() == context, "default SSL context was changed");
    }

    public static void main(String[] args) throws Exception {
        HostnameVerifier verifier = HttpsURLConnection.getDefaultHostnameVerifier();
        SSLSocketFactory factory = HttpsURLConnection.getDefaultSSLSocketFactory();
        SSLContext context = SSLContext.getDefault();

        Downloader fixture = new Downloader() {
            @Override public Response execute(Request request) {
                throw new AssertionError("No network call permitted during TLS regression");
            }
            @Override public CancellableCall executeAsync(Request request, Downloader.AsyncCallback callback) {
                throw new AssertionError("No network call permitted during TLS regression");
            }
        };

        // Regression covers every public init overload and confirms normal local configuration still works.
        NewPipe.init(fixture);
        unchanged(verifier, factory, context);
        NewPipe.init(fixture, Localization.DEFAULT);
        unchanged(verifier, factory, context);
        NewPipe.init(fixture, Localization.DEFAULT, ContentCountry.DEFAULT);
        unchanged(verifier, factory, context);
        check(NewPipe.getDownloader() == fixture, "extractor configuration retained");
        check(NewPipe.getPreferredLocalization() == Localization.DEFAULT, "localization retained");
        check(NewPipe.getPreferredContentCountry() == ContentCountry.DEFAULT, "country retained");

        try {
            NewPipe.trustEveryone();
            throw new AssertionError("Explicit unsafe trust override was not rejected");
        } catch (SecurityException expected) { checks++; }
        unchanged(verifier, factory, context);
        for (String name : new String[]{"dev.maxrave.pipepipe.extractor.NewPipe$1", "dev.maxrave.pipepipe.extractor.NewPipe$2"}) {
            try {
                Class.forName(name, false, NewPipe.class.getClassLoader());
                throw new AssertionError("Unsafe anonymous TLS class still present");
            } catch (ClassNotFoundException expected) { checks++; }
        }
        System.out.println(checks + " patched PipePipe TLS checks passed (offline synthetic downloader)");
    }
}
