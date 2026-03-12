package worker;

public interface Worker extends Runnable {
    int getId();

    boolean isWorking();

    void stop();
}
