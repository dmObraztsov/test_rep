import config.PizzaShopConfig;
import logger.Logger;
import model.PizzaOrder;
import storage.SynchronizedOrderQueue;
import storage.SynchronizedWarehouse;
import worker.Baker;
import worker.Courier;
import worker.Worker;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

public class PizzaShop {
    private final PizzaShopConfig config;
    private final SynchronizedOrderQueue orderQueue;
    private final SynchronizedWarehouse warehouse;
    private final List<Thread> workerThreads = new ArrayList<>();
    private final List<Worker> workers = new ArrayList<>();
    private final AtomicInteger orderCounter = new AtomicInteger(0);
    private final List<PizzaOrder> allOrders = new ArrayList<>();

    public PizzaShop(PizzaShopConfig config) {
        this.config = config;
        this.orderQueue = new SynchronizedOrderQueue();
        this.warehouse = new SynchronizedWarehouse(config.warehouseCapacity);
    }

    public void start() {
        Logger.info("Пиццерия начинает работу...");
        createWorkers();

        for (Worker w : workers) {
            Thread thread = new Thread(w);
            workerThreads.add(thread);
            thread.start();
        }

        long start = System.currentTimeMillis();
        while (System.currentTimeMillis() - start < config.workingTime) {
            generateOrder();
            try {
                Thread.sleep(1000L / config.ordersPerSecond);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }

        shutdown();
    }

    private void createWorkers() {
        for (PizzaShopConfig.BakerConfig bakerConfig : config.bakers) {
            workers.add(new Baker(bakerConfig.id, bakerConfig.cookingTime, orderQueue, warehouse));
        }
        for (PizzaShopConfig.CourierConfig courierConfig : config.couriers) {
            workers.add(new Courier(courierConfig.id, courierConfig.bagCapacity, courierConfig.deliveryTime, warehouse));
        }
    }

    private void generateOrder() {
        PizzaOrder order = new PizzaOrder(orderCounter.incrementAndGet());
        synchronized (allOrders) {
            allOrders.add(order);
        }
        orderQueue.enqueue(order);
        Logger.logOrder(order);
    }

    private void shutdown() {
        Logger.info("Время работы истекло. Запускаем корректное завершение...");

        for (Worker w : workers) {
            if (w instanceof Baker) {
                w.stop();
            }
        }

        waitUntil(() -> warehouse.getReceivedCount() >= allOrders.size(), 20_000L);

        for (Worker w : workers) {
            if (w instanceof Courier) {
                w.stop();
            }
        }

        waitUntil(() -> getActuallyDeliveredCount() >= allOrders.size(), 20_000L);

        for (Thread t : workerThreads) {
            t.interrupt();
        }
        for (Thread t : workerThreads) {
            try {
                t.join(1000L);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }

        Logger.info("=== ИТОГО ===");
        Logger.info("Заказов реально доставлено: " + getActuallyDeliveredCount());
        Logger.info("Всего заказов в системе: " + allOrders.size());
        Logger.info("=== ПИЦЦЕРИЯ ЗАКРЫТА ===");
    }

    private void waitUntil(Check check, long timeoutMs) {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (!check.done() && System.currentTimeMillis() < deadline) {
            try {
                Thread.sleep(100);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }

    private long getActuallyDeliveredCount() {
        synchronized (allOrders) {
            return allOrders.stream().filter(o -> o.getState() == PizzaOrder.OrderState.DELIVERED).count();
        }
    }

    private interface Check {
        boolean done();
    }
}
