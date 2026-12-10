package android.os;

/** Process identity for Modern host tests that exercise framework lifecycle callbacks. */
public final class Process {
    private static final ThreadLocal<int[]> identity = new ThreadLocal<>();

    private Process() { }

    public static void setTestIdentity(int pid, int uid) {
        identity.set(new int[] {pid, uid});
    }

    public static void clearTestIdentity() {
        identity.remove();
    }

    public static int myPid() {
        return testIdentity("myPid")[0];
    }

    public static int myUid() {
        return testIdentity("myUid")[1];
    }

    public static int myTid() {
        return testIdentity("myTid")[0];
    }

    private static int[] testIdentity(String method) {
        int[] current = identity.get();
        if (current != null) return current;
        throw new RuntimeException("Method " + method + " in android.os.Process not mocked.");
    }
}
