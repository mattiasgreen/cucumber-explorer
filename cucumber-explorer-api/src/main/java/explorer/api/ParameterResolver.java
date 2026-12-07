package explorer.api;

import java.util.List;

/**
 * Resolves the {@link RunParameter}s applicable to a given {@link SliceDescriptor}.
 */
@FunctionalInterface
public interface ParameterResolver {
    List<RunParameter> resolve(SliceDescriptor slice);
}
