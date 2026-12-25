import com.glyphix.app.logic.update.ContributorRefreshPolicy;
public final class ContributorRefreshPolicyTest {
    private static void check(boolean b){if(!b)throw new AssertionError("contributor refresh policy");}
    public static void main(String[] args){
        long now=10_000_000L;
        check(ContributorRefreshPolicy.due(now,0));
        check(!ContributorRefreshPolicy.due(now,now));
        check(!ContributorRefreshPolicy.due(now,now-ContributorRefreshPolicy.INTERVAL_MS+1));
        check(ContributorRefreshPolicy.due(now,now-ContributorRefreshPolicy.INTERVAL_MS));
        check(ContributorRefreshPolicy.due(now,now+1));
        check(ContributorRefreshPolicy.validLogin("colmlenehan-gh"));
        check(ContributorRefreshPolicy.validLogin("github-actions[bot]"));
        check(!ContributorRefreshPolicy.validLogin("../secret"));
        check(!ContributorRefreshPolicy.validLogin("test?token=x"));
        check(ContributorRefreshPolicy.validCount(118));
        check(!ContributorRefreshPolicy.validCount(-1));
        check(!ContributorRefreshPolicy.validCount(Long.MAX_VALUE));
        System.out.println("12 contributor refresh policy checks passed");
    }
}
