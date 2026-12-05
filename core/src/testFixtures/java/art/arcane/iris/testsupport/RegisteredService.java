package art.arcane.iris.testsupport;

import art.arcane.iris.spi.IrisServices;

import static org.mockito.Mockito.mock;

public final class RegisteredService<T> implements AutoCloseable {
    private final Class<T> type;
    private final T service;

    private RegisteredService(Class<T> type, T service) {
        this.type = type;
        this.service = service;
        IrisServices.register(type, service);
    }

    public static <T> RegisteredService<T> mocked(Class<T> type) {
        return new RegisteredService<>(type, mock(type));
    }

    public static <T> RegisteredService<T> of(Class<T> type, T service) {
        return new RegisteredService<>(type, service);
    }

    public T service() {
        return service;
    }

    @Override
    public void close() {
        IrisServices.remove(type);
    }
}
