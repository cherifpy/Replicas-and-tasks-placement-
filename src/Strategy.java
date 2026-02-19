import org.chocosolver.solver.Model;
import org.chocosolver.solver.search.strategy.assignments.DecisionOperatorFactory;
import org.chocosolver.solver.search.strategy.decision.Decision;
import org.chocosolver.solver.search.strategy.strategy.AbstractStrategy;
import org.chocosolver.solver.variables.IntVar;
import org.chocosolver.solver.variables.Task;
import org.chocosolver.util.sort.ArraySort;
import org.chocosolver.util.tools.ArrayUtils;

public class Strategy extends AbstractStrategy<IntVar> {
    // 2 dim arrays to store the variables
    // first dim: nodes, second dim: data
    IntVar[][] transferHeights;
    IntVar[][] transferStarts;
    // first dim: nodes, second dim: data, third dim: nb of works
    IntVar[][][] workHeights;
    IntVar[][][] workStarts;

    int[] data_sizes;
    int[] sortedDataBySize;
    int[][] works;
    int[] bandwidths;
    double[] cpu;
    int[] sortedNodesByBandwidth;
    int[] sortedNodesByCPU;


    public Strategy(Model m,
                    int[] data_sizes, int[][] works, int[] bandwidths, double[] cpu,
                    IntVar[][] transferHeights, IntVar[][] transferStarts,
                    IntVar[][][] workHeights, IntVar[][][] workStarts) {
        super(m,
                ArrayUtils.append(ArrayUtils.flatten(transferHeights),
                        ArrayUtils.flatten(transferStarts),
                        ArrayUtils.flatten(workHeights),
                        ArrayUtils.flatten(workStarts)));
        this.transferHeights = transferHeights;
        this.transferStarts = transferStarts;
        this.workHeights = workHeights;
        this.workStarts = workStarts;

        this.data_sizes = data_sizes;
        sortedDataBySize = ArrayUtils.linspace(0, data_sizes.length);
        ArraySort<?> sorter0 = new ArraySort<>(sortedDataBySize.length, false, true);
        sorter0.sort(sortedDataBySize, sortedDataBySize.length, (i, j) ->
        {
            int k = Integer.compare(data_sizes[j], data_sizes[i]);
            if (k == 0) {
                return Integer.compare(works[i].length, works[j].length);
            } else {
                return k;
            }
        });
        this.works = works;
        this.bandwidths = bandwidths;
        sortedNodesByBandwidth = ArrayUtils.linspace(0, bandwidths.length);
        ArraySort<?> sorter1 = new ArraySort<>(sortedNodesByBandwidth.length, false, true);
        sorter1.sort(sortedNodesByBandwidth, sortedNodesByBandwidth.length, (i, j) -> Integer.compare(bandwidths[j], bandwidths[i]));
        this.cpu = cpu;
        sortedNodesByCPU = ArrayUtils.linspace(0, cpu.length);
        ArraySort<?> sorter2 = new ArraySort<>(sortedNodesByCPU.length, false, true);
        sorter2.sort(sortedNodesByCPU, sortedNodesByCPU.length, (i, j) -> Double.compare(cpu[j], cpu[i]));
    }

    @Override
    public Decision<IntVar> getDecision() {
        // First, decide transfers
        for (int d : sortedDataBySize) {
            for (int n : sortedNodesByBandwidth) {
                if (!transferHeights[n][d].isInstantiated()) {
                    IntVar h = transferHeights[n][d];
                    int value = Math.random() < 0.5 ? 0 : 1;
                    return makeIntDecision(h, value);
                } else if (!transferStarts[n][d].isInstantiated() && transferHeights[n][d].isInstantiatedTo(1)) {
                    IntVar s = transferStarts[n][d];
                    return makeIntDecision(s, s.getLB());
                }
            }
        }
        // Then, decide works
        for (int n : sortedNodesByCPU) {
            for (int d : sortedDataBySize) {
                for (int j = 0; j < works[d].length; j++) {
                    if (!workHeights[n][d][j].isInstantiated() && transferHeights[n][d].isInstantiatedTo(1)) {
                        // we need to transfer data before working
                        IntVar h = workHeights[n][d][j];
                        int value = Math.random() < 0.5 ? 0 : 1;
                        return makeIntDecision(h, value);
                    } else if (!workStarts[n][d][j].isInstantiated() && workHeights[n][d][j].isInstantiatedTo(1)) {
                        IntVar s = workStarts[n][d][j];
                        return makeIntDecision(s, s.getLB());
                    }
                }
            }
        }
        return null;
    }
}
