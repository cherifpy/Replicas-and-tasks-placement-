import gnu.trove.list.array.TIntArrayList;
import gnu.trove.map.hash.TIntObjectHashMap;
import org.chocosolver.solver.Model;
import org.chocosolver.solver.Settings;
import org.chocosolver.solver.Solution;
import org.chocosolver.solver.Solver;
import org.chocosolver.solver.exception.ContradictionException;
import org.chocosolver.solver.search.limits.FailCounter;
import org.chocosolver.solver.search.limits.ICounter;
import org.chocosolver.solver.search.loop.lns.neighbors.INeighbor;
import org.chocosolver.solver.search.loop.lns.neighbors.SequenceNeighborhood;
import org.chocosolver.solver.search.strategy.Search;
import org.chocosolver.solver.search.strategy.selectors.values.IntDomainLast;
import org.chocosolver.solver.search.strategy.selectors.values.IntDomainMin;
import org.chocosolver.solver.search.strategy.selectors.variables.InputOrder;
import org.chocosolver.solver.variables.BoolVar;
import org.chocosolver.solver.variables.IntVar;
import org.chocosolver.solver.variables.Task;
import org.chocosolver.util.sort.ArraySort;
import org.chocosolver.util.tools.ArrayUtils;

import javax.xml.crypto.Data;
import java.io.File;
import java.io.FileWriter;
import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

public class
SchedulingWithDiffN_V2 {

    // Active/desactive la contrainte de partage de bande passante (capacite=1
    // par noeud pour les transferts). Activee par defaut : le master a une
    // bande passante sortante infinie, seule la bande passante entrante du
    // noeud limite le transfert -- un noeud ne peut donc recevoir qu'un seul
    // transfert a la fois. Desactivable pour experimentation.
    public static boolean ENABLE_BANDWIDTH_SHARING_CONSTRAINT = true;

    public static class state {
        int maxFlowTime;
        int timespane;

        public state(int maxFlowTime, int endTime) {
            this.maxFlowTime = maxFlowTime;
            this.timespane = endTime;
        }
    }

    public static class Job {
        IntVar startTime;
        IntVar endTime;

        public Job(IntVar startTime, IntVar endTime) {
            this.startTime = startTime;
            this.endTime = endTime;
        }
    }

    public static class TransferConfig {
        int jobIndex;
        int startTime;
        int endTime;
        int nodeIndex;

        public TransferConfig(int jobIndex, int startTime, int endTime, int nodeIndex) {
            this.jobIndex = jobIndex;
            this.startTime = startTime;
            this.endTime = endTime;
            this.nodeIndex = nodeIndex;
        }

    }

    public static class WorkConfig {
        int taskindex;
        int jobIndex;
        int startTime;
        int endTime;
        int nodeIndex;

        public WorkConfig(int taskindex, int jobindex, int startTime, int endTime, int nodeIndex) {
            this.taskindex = taskindex;
            this.jobIndex = jobindex;
            this.startTime = startTime;
            this.endTime = endTime;
            this.nodeIndex = nodeIndex;
        }
    }

    public static class SchedulingResult {
        public List<TransferConfig> transfers = new ArrayList<>();
        public List<WorkConfig> worksExec = new ArrayList<>();

        public SchedulingResult(List<TransferConfig> transfers, List<WorkConfig> worksExec) {
            this.transfers = transfers;
            this.worksExec = worksExec;
        }
    }

    public static void writeWorkConfigCSV(List<WorkConfig> works, String path) throws Exception {
        FileWriter writer = new FileWriter(path);
        // Header
        writer.write("task_index,job_index,start_time,end_time,node_index\n");
        // Rows
        for (WorkConfig w : works) {
            writer.write(
            w.taskindex + "," +
                    w.jobIndex + "," +
                    w.startTime + "," +
                    w.endTime + "," +
                    w.nodeIndex + "\n"
            );
        }
        writer.close();
    }

    public void writeNodeConfigCSV(List<Main.NodeConfig> nodes, String path) throws Exception {
        FileWriter writer = new FileWriter(path);

        // header
        writer.write("bandwidth,computation_nodes,energy_consumption\n");

        // rows
        for (Main.NodeConfig n : nodes) {
            writer.write(n.bandwidth + "," + n.computationNodes + "," + n.energyConsumption + "\n");
        }

        writer.close();
    }

    public static void writeTransferConfigCSV(List<TransferConfig> transfers, String path) throws Exception {
        FileWriter writer = new FileWriter(path);

        // header
        writer.write("job_index,start_time,end_time,node_index\n");

        // rows
        for (TransferConfig t : transfers) {
            writer.write(t.jobIndex + "," + t.startTime + "," + t.endTime + "," + t.nodeIndex + "\n");
        }

        writer.close();
    }

    public static SchedulingResult runScheduler(int nb_nodes, int nb_data, int[] data_sizes, int[][] works, int[] jobs_type, int[] bandwidths, double[] cpus, int[] storage_capacity, int[] starting_times, Model[] models, int pos, boolean solve, int lambda_, String instance) {
        final int CPU_UNIT = 1; // to scale cpu speeds
        // compute an upper bound on makespan (same idea as python)
        long makespanLong = 0;

        long sumData = 0;
        for (int s : data_sizes) sumData += s;

        int minBandwidth = Integer.MAX_VALUE;
        for (int b : bandwidths) if (b < minBandwidth) minBandwidth = b;

        makespanLong = sumData / Math.max(1, minBandwidth);

        long totalWork = 0;
        for (int[] wl : works) for (int w : wl) totalWork += w;

        double maxCpu = 0;
        for (double c : cpus) if (c > maxCpu) maxCpu = c;

        int maxStartingTime = 0;
        for (int s : starting_times) if (s > maxStartingTime) maxStartingTime = s;

        makespanLong += 0;
        makespanLong += totalWork * CPU_UNIT * Math.max(1, maxCpu);
        makespanLong *= 2;
        // The bound above only covers transfer+processing time from t=0; jobs
        // arriving late (starting_times) need that budget on top of their own
        // arrival, otherwise a slow-node transfer for a late job can end after
        // the bound, producing an invalid (lb > ub) IntVar domain at creation.
        makespanLong += maxStartingTime;

        int makespan = (int) Math.min(makespanLong, Integer.MAX_VALUE / 2);

        System.out.println("Computed makespan upper bound: " + makespan);
        // print inputs (summary)
        System.out.println("DATA");
        for (int i = 0; i < nb_data; i++) {
            System.out.println(" Data " + i + ": size=" + data_sizes[i] + " MB, works=" + Arrays.toString(works[i]) + " arrival=" + starting_times[i]);
        }
        System.out.println("NODES");
        for (int j = 0; j < nb_nodes; j++) {
            System.out.println(" Node " + j + ": bandwidth=" + bandwidths[j] + " MB/s, cpu=" + cpus[j] + " units/s");
        }

        System.out.printf("makespan = %d;%n", makespan);
        System.out.printf("nb_data = %d;%n", nb_data);
        System.out.printf("nb_nodes = %d;%n", nb_nodes);

        System.out.printf("data_sizes = %s;%n", Arrays.toString(data_sizes));
        System.out.printf("starting_times = %s;%n", Arrays.toString(starting_times));
        System.out.printf("nb_works = %s;%n", Arrays.toString(Arrays.stream(works).mapToInt(arr -> arr.length).toArray()));
        System.out.printf("work_duration = %s;%n", Arrays.toString(Arrays.stream(works).map(w -> w[0]).toArray()));
        System.out.printf("bandwidths = %s;%n", Arrays.toString(bandwidths));
        System.out.printf("cpus = %s;%n", Arrays.toString(cpus));

        // ----- MODEL -----
        Model model = new Model("Bag of Tasks Scheduling (Java)", Settings.dev().setLCG(false).setWarnUser(true));
        //Settings.dev()
        //        .setLCG(false)
        //        .setWarnUser(true);
        // Arrays for transfer tasks and heights
        Task[][] transferTasks = new Task[nb_nodes][nb_data];
        BoolVar[][] transferHeights = new BoolVar[nb_nodes][nb_data];

        // Create transfer tasks: one per (node, data)
        for (int j = 0; j < nb_nodes; j++) {
            for (int i = 0; i < nb_data; i++) {
                IntVar s = model.intVar("start_transfer_d" + i + "_n" + j, starting_times[i], makespan, true);
                int d = (int) Math.ceil((double) data_sizes[i] / (double) bandwidths[j]);
                IntVar durationVar = model.intVar(d);
                IntVar end = model.intVar("end_transfer_d" + i + "_n" + j, starting_times[i] + d, makespan, true);
                BoolVar h;
                if (data_sizes[i] > storage_capacity[j]) {
                    h = model.boolVar("height_transfer_d" + i + "_n" + j, false);
                    //model.arithm(h, "=", 0).post();
                }else{
                    h = model.boolVar("height_transfer_d" + i + "_n" + j);
                }

                Task t = new Task(s, durationVar, end);
                transferTasks[j][i] = t;
                transferHeights[j][i] = h;
                // Reduction de l'espace de recherche : si la donnee i ne peut pas
                // tenir dans l'espace de stockage du noeud j, le transfert vers j
                // est impossible -> on fixe la variable a 0.

            }
        }

        // ----- WORK BLOCKS (counting encoding) -----
        // For each (data i, node j): exactly 2 decision variables instead of
        // one IntVar pair per individual task -- count[i][j] = number of
        // tasks of i assigned to j, blockTasks[i][j] = the contiguous block
        // those tasks form on j (they always run back-to-back with no gaps,
        // same as the per-task chaining this replaces enforced: with a
        // single start/end per (i,j) there is no room left for another
        // data's task to be interleaved in between). This replaces
        // jobNodes/jobStarts/jobDurations/jobEnds (one IntVar per task, each
        // with a domain over all nb_nodes nodes) with a fixed nb_data x
        // nb_nodes grid, so the per-node resource constraint below only has
        // to reason about nb_data blocks per node instead of
        // nb_data x avg_tasks_per_data individual tasks.
        IntVar[][] count = new IntVar[nb_data][nb_nodes];
        Task[][] blockTasks = new Task[nb_data][nb_nodes];
        int[][] unitDur = new int[nb_data][nb_nodes];

        IntVar[][] nb_transfers = new IntVar[nb_data][nb_nodes];
        for (int i = 0; i < nb_data; i++) {
            for (int j = 0; j < nb_nodes; j++) {
                nb_transfers[i][j] = transferHeights[j][i].intVar();
            }
        }

        int factor = 1;
        for (int i = 0; i < nb_data; i++) {
            int[] wl = works[i];

            IntVar transfers_counter = model.intVar(0, nb_nodes);
            model.sum(nb_transfers[i], "=", transfers_counter).post();

            for (int j = 0; j < nb_nodes; j++) {
                unitDur[i][j] = (int) (wl[0] * cpus[j]);
                boolean nodeExcluded = data_sizes[i] > storage_capacity[j];

                count[i][j] = model.intVar("count_d" + i + "_n" + j, 0, nodeExcluded ? 0 : wl.length);
                IntVar blockStart = model.intVar("start_d" + i + "_n" + j, starting_times[i], makespan, true);
                IntVar blockDur = count[i][j].mul(unitDur[i][j]).intVar();
                IntVar blockEnd = model.intVar("end_d" + i + "_n" + j, starting_times[i], makespan, true);
                blockTasks[i][j] = new Task(blockStart, blockDur, blockEnd);

                // transferHeights[j][i] <=> at least one task of i lands on j
                model.reifXrelC(count[i][j], ">=", 1, transferHeights[j][i]);

                // the block can only start once the transfer to j has finished
                model.impXrelYC(blockStart, ">=", transferTasks[j][i].getEnd(), 0, transferHeights[j][i]);

                // inactive slot: pin its start to starting_times[i] (blockDur
                // is then forced to 0) so it can never win the max() used for
                // the flow-time objective further down.
                model.impXrelC(blockStart, "=", starting_times[i], transferHeights[j][i].not());

                // Transfer_time <= factor * sum(execution_time), only binding
                // when i is replicated (transferred to >1 node) and actually
                // placed on j -- blockDur is already the total execution time
                // of i on j, no per-task sum needed anymore.
                if (factor > 0) {
                    BoolVar h = transfers_counter.gt(1).and(transferHeights[j][i]).boolVar();
                    model.ifThen(h, model.arithm(blockDur, ">=", transferTasks[j][i].getDuration().getValue() * factor));
                }
            }

            model.sum(count[i], "=", wl.length).post();
        }




        // ----- STORAGE CONSTRAINT -----
        // Data i occupies storage on node j from the moment its transfer to j
        // starts until the last work assigned to that node for that data
        // finishes (release time) -- that's when it can be deleted locally.
        Task[][] storageTasks = new Task[nb_nodes][nb_data];
        IntVar[][] storageHeights = new IntVar[nb_nodes][nb_data];
        for (int i = 0; i < nb_data; i++) {
            for (int j = 0; j < nb_nodes; j++) {
                IntVar transferStart = transferTasks[j][i].getStart();

                // release_ij is now simply the block's own end -- no more
                // per-task candidateEnds/max, the block already carries a
                // single, consistent end time (0-duration and pinned to
                // starting_times[i] when count[i][j]==0, see above).
                IntVar storageDuration = model.intVar("storage_duration_d" + i + "_n" + j, 0, makespan, true);
                storageTasks[j][i] = new Task(transferStart, storageDuration, blockTasks[i][j].getEnd());
                storageHeights[j][i] = transferHeights[j][i].mul(data_sizes[i]).intVar();
            }
        }
        for (int j = 0; j < nb_nodes; j++) {
            model.cumulative(storageTasks[j], storageHeights[j], model.intVar(storage_capacity[j])).post();
        }

        // ----- CONSTRAINTS -----
        // Cumulative constraints for transfers on each node (capacity = 1)
        // -> modelise le partage de bande passante (un seul transfert a la fois par noeud)
        if (ENABLE_BANDWIDTH_SHARING_CONSTRAINT) {
            for (int j = 0; j < nb_nodes; j++) {
                Task[] tasksForNode = new Task[nb_data];
                IntVar[] heightsForNode = new IntVar[nb_data];
                for (int i = 0; i < nb_data; i++) {
                    tasksForNode[i] = transferTasks[j][i];
                    heightsForNode[i] = transferHeights[j][i];
                }
                // capacity = 1
                // System.out.printf("Task_%d -- duration= %s%n", j, tasksForNode[0].getDuration());
                model.cumulative(tasksForNode, heightsForNode, model.intVar(1)).post();
            }
        }
        // At least one transfer per data (sum over nodes heights[j][i] >= 1)
        for (int i = 0; i < nb_data; i++) {
            IntVar[] arr = new IntVar[nb_nodes];
            for (int j = 0; j < nb_nodes; j++) arr[j] = transferHeights[j][i];
            model.sum(arr, ">=", 1).post();
        }

        // A node executes at most one block at a time (mutual exclusion
        // between different data's work blocks on the same node). Replaces
        // the old 2D diffN over per-task (jobStarts, jobNodes, jobDurations)
        // -- that trick used the node index as a second packing dimension to
        // get "different node = no conflict" out of a single 2D diffN, which
        // is no longer needed now that each node already has its own fixed
        // slot in the (i,j) grid: it collapses to a plain per-node
        // cumulative(capacity=1), the same pattern already used for storage
        // and for the bandwidth-sharing transfer constraint above. A block
        // with count[i][j]==0 has duration 0 and never occupies the node.
        for (int j = 0; j < nb_nodes; j++) {
            Task[] blocksForNode = new Task[nb_data];
            IntVar[] blockHeights = new IntVar[nb_data];
            for (int i = 0; i < nb_data; i++) {
                blocksForNode[i] = blockTasks[i][j];
                blockHeights[i] = model.intVar(1);
            }
            model.cumulative(blocksForNode, blockHeights, model.intVar(1)).post();
        }


        // Transfer_time <= factor * sum(execution_time)
        //int factor = 1;
        //for (int i = 0; i < nb_data && factor > 0; i++) {
        //    for (int j = 0; j < nb_nodes; j++) {
        //        IntVar[] executions = new IntVar[works[i].length];
        //        for (int k = 0; k < executions.length; k++) {
        //            IntVar job_duration = model.mul(jobDurations[i][k], (int)cpus[j]);
        //            executions[k] = model.isEq(jobNodes[i][k], j).mul(job_duration).intVar();
        //        }
        //        model.sum(executions, ">=", transferHeights[j][i], transferTasks[j][i].getDuration().getValue() * factor).post();
        //    }
        //}
        //IntVar[] nb_transfers = new IntVar[nb_data];
        //for (int i = 0; i < nb_data && factor > 0; i++) {
        //    IntVar[] tmp = new IntVar[nb_nodes];
        //    for (int j = 0; j < nb_nodes; j++) {
        //        tmp[j] = transferHeights[j][i];
        //    }
        //    model.sum(tmp, "=", nb_transfers[i]);
        //}

        //for (int i = 0; i < nb_data && factor > 0; i++) {
        //
        //    for (int j = 0; j < nb_nodes; j++) {
        //        IntVar[] executions = new IntVar[works[i].length];
        //        for (int k = 0; k < executions.length; k++) {
        //            IntVar job_duration = model.mul(jobDurations[i][k], (int)cpus[j]);
        //            executions[k] = model.isEq(jobNodes[i][k], j).mul(job_duration).intVar();
        //        }
        //        //IntVar par1 = model.mul()
        //        model.sum(executions, ">=", transferHeights[j][i], (int) Math.ceil((double) data_sizes[i] / (double) bandwidths[j]) * factor).post();
        //    }
        //
        //
        //}
        // ----- OBJECTIVE Make span-----
        //makespan var and ensure it's >= all end
        boolean makespan_obj = false;
        final IntVar[] objectives = new IntVar[3];
        //if (makespan_obj) {
            /*IntVar makespanVar = model.intVar("makespan", 0, makespan);

            // collect all work ends
            IntVar[] endsArr = new IntVar[workTasks.size()];
            int index = 0;
            for (Main.WorkEntry we : workTasks) {
                endsArr[index] = model.intVar(0, we.task.getEnd().getUB());
                model.impXrelYC(we.task.getEnd(), "=", endsArr[index], 0, we.height.asBoolVar());
                model.impXrelC(endsArr[index], "=", 0, we.height.asBoolVar().not());
                index++;
            }
            //
            new Constraint("max", new PropMax(endsArr, makespanVar)).post();
            //model.max(makespanVar, endsArr).post();// -- post max constraint between makespanVar and all ends
            // minimize makespan
            model.setObjective(false, makespanVar); // false => MINIMIZE (see Choco API)*/
        //} else {
        IntVar[] all_flow_time = new IntVar[nb_data];
        IntVar[] jobs_ends = new IntVar[nb_data];
        for (int i = 0; i < nb_data; i++) {
            jobs_ends[i] = model.intVar(0, makespan);
            IntVar[] endsForData = new IntVar[nb_nodes];
            for (int j = 0; j < nb_nodes; j++) endsForData[j] = blockTasks[i][j].getEnd();
            model.max(jobs_ends[i], endsForData).post();

            //IntVar flow = model.intVar(0, makespan);
            //model.arithm(end_time, "-", flow, "=", starting_times[i]).post();
            IntVar flow = model.intView(1, jobs_ends[i], -starting_times[i]);
            all_flow_time[i] = flow;
        }
        IntVar maxFlowTime = model.intVar("max_flow_time", 0, 999_999);
        model.max(maxFlowTime, all_flow_time).post();

        IntVar sumFlowTime = model.intVar("sum_flow_time", 0, 999_999);
        model.sum(all_flow_time, "=", sumFlowTime).post();

        IntVar max_makespan = model.intVar("makespan", 0,999_999);
        model.max(max_makespan, jobs_ends).post();
        //model.setObjective(false, maxFlowTime);
        objectives[0] = sumFlowTime;
        objectives[1] = maxFlowTime;
        objectives[2] = max_makespan;
        //}

        //----- SOLVER -----
        Solver solver = model.getSolver();
        List<TransferConfig> transfersList = new ArrayList<>();
        List<WorkConfig> worksList = new ArrayList<>();
        model.displayVariableOccurrences();
        model.displayPropagatorOccurrences();

        IntVar[] decisionVars = decisionVariables(nb_nodes, nb_data, count, blockTasks, transferHeights, transferTasks);
        hints(nb_nodes, nb_data, data_sizes, works, cpus, solver, count);

        //solver.setNoGoodRecordingFromRestarts();
        ArraySort<?> sorter = new ArraySort<>(nb_nodes, false, true);
        int[] cidx = ArrayUtils.array(0, nb_nodes - 1);
        sorter.sort(cidx, nb_nodes, (i, j) -> (int) ((cpus[i] - cpus[j]) * 1000));
        /*final IntStrategy strat = Search.intVarSearch(
                new InputOrder<>(model), new IntDomainLast(model.getSolver().defaultSolution(), var -> {
            if (var.getName().startsWith("node_work_d")) {
                int i = 0;
                while (i < nb_nodes) {
                    if (var.contains(cidx[i])) {
                        return cidx[i];
                    }
                    i++;
                }
            }
            return var.getLB();
        }, (i, j) -> true), decisionVars);
        solver.setSearch(Search.lastConflict(new AbstractStrategy<>(model, decisionVars) {


            @Override
            public Decision<IntVar> getDecision() {
                IntDecision dec = (IntDecision) strat.getDecision();
                if (dec != null && dec.getDecisionVariable().getName().startsWith("start_")) {
                    dec.setRefutable(false);
                }
                return dec;
            }
        }, 2));
        */
        solver.setSearch(
                Search.lastConflict(
                        Search.intVarSearch(new InputOrder<>(model),
                                new IntDomainLast(model.getSolver().defaultSolution(),
                                        new IntDomainMin(), (i, j) -> true),
                                decisionVars), 2)
        );
        if (solve || pos == 1) {
            setLNS(solver,
                new SequenceNeighborhood(
                    getNeighbor1(nb_data, nb_nodes, starting_times, count, blockTasks),
                    getNeighbor2(nb_data, nb_nodes, starting_times, count, blockTasks),
                    getNeighbor3(nb_data, nb_nodes, starting_times, count, blockTasks),
                    getNeighbor1bis(nb_data, nb_nodes, starting_times, count, blockTasks),
                    getNeighbor2bis(nb_data, nb_nodes, starting_times, count, blockTasks),
                    getNeighbor3bis(nb_data, nb_nodes, starting_times, count, blockTasks),
                    getNeighbor4bis(nb_data, nb_nodes, starting_times, count, blockTasks)
                ),
                new FailCounter(model, nb_data * nb_nodes * 100));
        } else if (pos == 2) {
            setLNS(solver,
                new SequenceNeighborhood(
                    getNeighbor1bis(nb_data, nb_nodes, starting_times, count, blockTasks),
                    getNeighbor3bis(nb_data, nb_nodes, starting_times, count, blockTasks)
                ),
                new FailCounter(model, nb_data * nb_nodes * 50));
        } else if (pos == 3) {
            setLNS(solver,
                new SequenceNeighborhood(
                    getNeighbor1(nb_data, nb_nodes, starting_times, count, blockTasks),
                    getNeighbor2bis(nb_data, nb_nodes, starting_times, count, blockTasks),
                    getNeighbor3bis(nb_data, nb_nodes, starting_times, count, blockTasks)
                ),
                new FailCounter(model, nb_data * nb_nodes * 100));
        }
        //solver.setRestarts(i -> solver.getFailCount() > i, new GeometricalCutoff(600, 1.01), 50_000);

        solver.showShortStatistics();
        solver.limitTime(System.getenv("V2_TIME_LIMIT") != null ? System.getenv("V2_TIME_LIMIT") : "150s");
        //solver.showDecisions(() -> "" + model.getEnvironment().getWorldIndex());
        //solver.showContradiction();
        //solver.showRestarts(()->"R:"+model.getEnvironment().getWorldIndex());
        boolean[] found = {false};
        solver.onSolution(() -> {
            found[0] = true;
            //if (makespan_obj) {
            //    System.out.println("Solution found with max makespan = " + model.getObjective().asIntVar().getValue());
            //} else {
            //    System.out.println("Solution found with max Flow Time = " + model.getObjective().asIntVar().getValue());
            //}

            transfersList.clear();
            worksList.clear();
            for (int j = 0; j < nb_nodes ; j++) {
                for (int i = 0; i < nb_data; i++) {
                    if (transferHeights[j][i].getValue() == 1) {
                        // Expand the (i,j) block back into one CSV row per
                        // individual task, contiguous from the block start,
                        // to keep the output format identical to the
                        // per-task model (task_index/job_index/start/end/node)
                        // -- required by validate_solution.py, gantt.py and
                        // comparisons with the V1/AG outputs.
                        int nbTasks = count[i][j].getValue();
                        int t0 = blockTasks[i][j].getStart().getValue();
                        for (int t = 0; t < nbTasks; t++) {
                            int s = t0 + t * unitDur[i][j];
                            int e = s + unitDur[i][j];
                            worksList.add(new WorkConfig(t, i, s, e, j));
                        }

                        TransferConfig tmp_transfer = new TransferConfig(i, transferTasks[j][i].getStart().getValue(), transferTasks[j][i].getEnd().getValue(), j);
                        transfersList.add(tmp_transfer);
                    }
                }
            }

            System.out.printf("M%d: SumFlow %d; MaxFlow %d; Nb Transfers %d ;Time %.2f; Num Sol %d; \n", pos, objectives[0].getValue(), objectives[1].getValue(), transfersList.size(), solver.getTimeCount(), solver.getSolutionCount());



            String basePath = "/Users/cherif/Documents/Traveaux/Flowtime 2/results-"+lambda_+ File.separator + instance;

            // ---- Pure Java JSON saving ----
            //String worksJson = toJsonArray(result.worksExec);
            //String transfersJson = toJsonArray(result.transfers);
            //System.out.println(""+result.worksExec);
            try {
                writeWorkConfigCSV(worksList,basePath + "/works_exec_solution.csv" );
                writeTransferConfigCSV(transfersList, basePath + "/transfers_solution.csv");
            } catch (Exception e) {
                throw new RuntimeException(e);
            }

        });
        //solver.findLexOptimalSolution(objectives, false);

        if (solve) {
            solver.findOptimalSolution(objectives[0], false);
            if (!found[0]) {
                System.out.println("No solution found");
            }
        } else {
            model.setObjective(false, objectives[0]);
            models[pos] = model;
        }

        SchedulingResult result = new SchedulingResult(transfersList, worksList);
        return result;
    }

    static void setLNS(Solver solver, INeighbor neighbor, ICounter restartCounter) {
        MyMoveLNS lns = new MyMoveLNS(solver.getMove(), neighbor, restartCounter);
        solver.setMove(lns);
    }

    private static IntVar[] decisionVariables(int nb_nodes, int nb_data, IntVar[][] count, Task[][] blockTasks, BoolVar[][] transferHeights, Task[][] transferTasks) {
        List<IntVar> vars = new ArrayList<>();
        for (int i = 0; i < nb_data; i++) {
            for (int j = 0; j < nb_nodes; j++) {
                vars.add(count[i][j]);
                vars.add(blockTasks[i][j].getStart());
            }
        }
        for (int i = 0; i < nb_data; i++) {
            for (int j = 0; j < nb_nodes; j++) {
                vars.add(transferHeights[j][i]);
                vars.add(transferTasks[j][i].getStart());
            }
        }
        IntVar[] decisionVars = vars.toArray(new IntVar[0]);
        return decisionVars;
    }

    private static void hints(int nb_nodes, int nb_data, int[] data_sizes, int[][] works, double[] cpus, Solver solver, IntVar[][] count) {
        // Starting point adapted to the counting encoding: spread each
        // data's tasks over up to 3 fast nodes (largest share on the
        // fastest, round-robin across data) instead of a single node --
        // with nb_nodes now the dominant factor in the search space (vs
        // nb_tasks under the old per-task hints), concentrating everything
        // on one node leaves the LNS too much rebalancing work to do from a
        // degenerate starting point.
        ArraySort<?> sorter = new ArraySort<>(nb_data, false, true);
        int[] didx = ArrayUtils.array(0, nb_data - 1);
        sorter.sort(didx, nb_data, (i, j) -> {
            int diff = data_sizes[j] - data_sizes[i];
            if (diff == 0) {
                diff = works[j].length * works[j][0] - works[i].length * works[i][0];
            }
            return diff;
        });
        ArraySort<?> nodeSorter = new ArraySort<>(nb_nodes, false, true);
        int[] cidx = ArrayUtils.array(0, nb_nodes - 1);
        nodeSorter.sort(cidx, nb_nodes, (i, j) -> (int) ((cpus[i] - cpus[j]) * 1000));

        int cursor = 0;
        for (int rank = 0; rank < nb_data; rank++) {
            int i = didx[rank];
            int nbTasks = works[i].length;
            int groups = Math.min(3, nbTasks);
            int remaining = nbTasks;
            for (int g = 0; g < groups; g++) {
                int node = cidx[cursor % nb_nodes];
                cursor++;
                int share = (g == groups - 1) ? remaining : Math.max(1, remaining / (groups - g));
                solver.addHint(count[i][node], share);
                remaining -= share;
            }
        }
    }

    private static void hints2(int nb_nodes, int nb_data, int[] data_sizes, int[][] works, double[] cpus, Solver solver, IntVar[][] jobNodes) {

        // ---- Thresholds pour classifier "volumineux" vs "léger" ----
        int medianData = median(data_sizes);
        int[] workLoads = new int[nb_data];
        for (int i = 0; i < nb_data; i++) {
            workLoads[i] = works[i].length * works[i][0];
        }
        int medianWork = median(workLoads);

        // ---- Classification des nœuds en 4 catégories ----
        // Les nœuds sont triés par cpus[], les intervalles sont basés sur NB_NODES
        // Cat 0: [0,     0.24*N)  → CPU++ / BW--
        // Cat 1: [0.24N, 0.50N)  → CPU-- / BW--
        // Cat 2: [0.50N, 0.74N)  → CPU++ / BW++
        // Cat 3: [0.74N, N)      → CPU-- / BW++

        // On trie les nœuds par CPU décroissant pour avoir un ordre cohérent
        ArraySort<?> nodeSorter = new ArraySort<>(nb_nodes, false, true);
        int[] cidx = ArrayUtils.array(0, nb_nodes - 1);
        nodeSorter.sort(cidx, nb_nodes, (i, j) -> (int) ((cpus[j] - cpus[i]) * 1000)); // décroissant

        // Intervalles de catégories
        int[] catStart = new int[4];
        int[] catEnd   = new int[4];
        double[] sizes = {0.24, 0.26, 0.24, 0.26};
        double cumul = 0;
        for (int c = 0; c < 4; c++) {
            catStart[c] = (int) Math.round(cumul * nb_nodes);
            cumul += sizes[c];
            catEnd[c]   = (int) Math.round(cumul * nb_nodes);
        }

        // Curseurs par catégorie (round-robin à l'intérieur de chaque cat)
        int[] catCursors = new int[4];
        for (int c = 0; c < 4; c++) catCursors[c] = catStart[c];

        // Fonction helper : prochain nœud dans une catégorie (round-robin)
        // On l'inlinera ci-dessous

        // ---- Tri des données : les plus volumineuses en premier ----
        ArraySort<?> dataSorter = new ArraySort<>(nb_data, false, true);
        int[] didx = ArrayUtils.array(0, nb_data - 1);
        dataSorter.sort(didx, nb_data, (i, j) -> {
            int diff = data_sizes[j] - data_sizes[i];
            if (diff == 0) diff = workLoads[j] - workLoads[i];
            return diff;
        });

        // ---- Dispatch ----
        for (int i = 0; i < nb_data; i++) {
            int di = didx[i];
            boolean bigData = data_sizes[di] >= medianData;
            boolean bigWork = workLoads[di]  >= medianWork;

            // Choix de la catégorie selon la matrice
            int targetCat;
            if      ( bigData &&  bigWork) targetCat = 2; // CPU++ BW++
            else if ( bigData && !bigWork) targetCat = 3; // CPU-- BW++
            else if (!bigData &&  bigWork) targetCat = 0; // CPU++ BW--
            else                           targetCat = 1; // CPU-- BW-- (léger)

            // Nœud cible via round-robin dans la catégorie
            int cursor = catCursors[targetCat];
            int nodeIdx = cidx[cursor];

            // Avancer le curseur (round-robin dans l'intervalle)
            catCursors[targetCat]++;
            if (catCursors[targetCat] >= catEnd[targetCat]) {
                catCursors[targetCat] = catStart[targetCat];
            }

            // Dispatch de tous les works du job sur ce nœud
            // (même logique de spread que l'original si vous voulez distribuer sur plusieurs nœuds)
            for (int k = 0; k < works[di].length; k++) {

                solver.addHint(jobNodes[di][k], nodeIdx);
            }
        }
    }

    private static void hints3(int nb_nodes, int nb_data, int[] data_sizes,
                               int[][] works, double[] cpus, int[] bandwidths,
                               Solver solver, IntVar[][] jobNodes) {

        double minCpu = Arrays.stream(cpus).min().getAsDouble();
        int minBw = Arrays.stream(bandwidths).min().getAsInt();

        // SEPT : trier les jobs par coût estimé croissant (plus court d'abord)
        int[] didx = ArrayUtils.array(0, nb_data - 1);
        ArraySort<?> sorter = new ArraySort<>(nb_data, false, true);
        sorter.sort(didx, nb_data, (i, j) -> {
            double costI = (double) data_sizes[i] * minBw
                    + (double) works[i].length * works[i][0] * minCpu;
            double costJ = (double) data_sizes[j] * minBw
                    + (double) works[j].length * works[j][0] * minCpu;
            return Double.compare(costI, costJ);
        });

        // Charge courante estimée par nœud
        double[] nodeLoad = new double[nb_nodes];

        for (int i = 0; i < nb_data; i++) {
            int di = didx[i];
            int workDuration = works[di][0];
            int dataSize = data_sizes[di];

            for (int k = 0; k < works[di].length; k++) {

                int bestNode = -1;
                double bestScore = Double.MAX_VALUE;

                for (int n = 0; n < nb_nodes; n++) {
                    double transferCost = (double) dataSize * bandwidths[n];
                    double execCost     = (double) workDuration * cpus[n];
                    double completionTime = nodeLoad[n] + transferCost + execCost;

                    if (completionTime < bestScore) {
                        bestScore = completionTime;
                        bestNode = n;
                    }
                }

                solver.addHint(jobNodes[di][k], bestNode);
                nodeLoad[bestNode] += (double) dataSize * bandwidths[bestNode]
                        + (double) workDuration * cpus[bestNode];
            }
        }
    }
    // Helper : médiane d'un tableau
    private static int median(int[] arr) {
        int[] sorted = arr.clone();
        Arrays.sort(sorted);
        return sorted[sorted.length / 2];
    }

    private static INeighbor getNeighbor0(int nb_data, int[][] works, int[] starting_times, IntVar[][] jobNodes, IntVar[][] jobStarts, IntVar[][] jobEnds) {
        return new INeighbor() {
            @Override
            public void recordSolution() {
            }

            @Override
            public void fixSomeVariables() throws ContradictionException {
            }

            @Override
            public void loadFromSolution(Solution solution) {
            }

            @Override
            public void restrictLess() {
            }
        };
    }

    // ----- LNS neighborhoods, ported to the counting encoding -----
    // The original per-task neighbors operated at (data, task) granularity;
    // count[i][j]/blockTasks[i][j] only expose (data, node) granularity, so
    // any neighbor that used to peel individual tasks off a specific node
    // now has to free that data's whole placement instead -- see the plan
    // (docs: harmonic-napping-wozniak.md) for the full reasoning. Where the
    // original excluded the exact recorded value via removeValue() to force
    // a genuine change (getNeighbor1/2/3), the ported version forbids the
    // recorded count on the targeted node specifically; the "bis" variants
    // keep the original's simpler "just free it, no exclusion" behaviour.

    private static INeighbor getNeighbor1(int nb_data, int nb_nodes, int[] starting_times, IntVar[][] count, Task[][] blockTasks) {
        return new INeighbor() {
            int[][] rc;
            int[][] rs;
            int[] maxs;
            int[] imaxs;
            int lim = 0;
            final ArraySort<?> sorter = new ArraySort<>(nb_data, false, true);

            @Override
            public void recordSolution() {
                rc = new int[nb_data][nb_nodes];
                rs = new int[nb_data][nb_nodes];
                maxs = new int[nb_data];
                imaxs = new int[nb_data];
                for (int i = 0; i < nb_data; i++) {
                    int worst = starting_times[i];
                    for (int j = 0; j < nb_nodes; j++) {
                        rc[i][j] = count[i][j].getValue();
                        rs[i][j] = blockTasks[i][j].getStart().getValue();
                        worst = Math.max(worst, blockTasks[i][j].getEnd().getValue());
                    }
                    maxs[i] = worst - starting_times[i];
                    imaxs[i] = i;
                }
                sorter.sort(imaxs, nb_data, (a, b) -> maxs[b] - maxs[a]);
                lim = 0;
            }

            @Override
            public void fixSomeVariables() throws ContradictionException {
                for (int i = 0; i < nb_data; i++) {
                    int ii = imaxs[i];
                    if (i == lim) {
                        // leave data ii free to be re-placed, but forbid
                        // repeating its previous dominant node exactly
                        int jStar = 0;
                        for (int j = 1; j < nb_nodes; j++) if (rc[ii][j] > rc[ii][jStar]) jStar = j;
                        if (rc[ii][jStar] > 0) count[ii][jStar].removeValue(rc[ii][jStar], this);
                    } else {
                        for (int j = 0; j < nb_nodes; j++) {
                            count[ii][j].instantiateTo(rc[ii][j], this);
                            blockTasks[ii][j].getStart().instantiateTo(rs[ii][j], this);
                        }
                    }
                }
            }

            @Override
            public void loadFromSolution(Solution solution) {
            }

            @Override
            public void restrictLess() {
                lim = (lim + 1) % nb_data;
            }
        };
    }

    private static INeighbor getNeighbor2(int nb_data, int nb_nodes, int[] starting_times, IntVar[][] count, Task[][] blockTasks) {
        // Originally swept, per data, each previously-used node in turn --
        // that finer sweep has no analog once count[i][j] is already the
        // finest per-(data,node) unit. Rather than duplicate getNeighbor1
        // (same "free one data" window, same worst-first order -- wasted
        // weight in the SequenceNeighborhood), this targets the
        // best-performing data first instead of the worst: occasionally
        // perturbing an already-good placement can unlock a better global
        // rearrangement that always chasing the worst offender misses.
        return new INeighbor() {
            int[][] rc;
            int[][] rs;
            int[] maxs;
            int[] imaxs;
            int lim = 0;
            final ArraySort<?> sorter = new ArraySort<>(nb_data, false, true);

            @Override
            public void recordSolution() {
                rc = new int[nb_data][nb_nodes];
                rs = new int[nb_data][nb_nodes];
                maxs = new int[nb_data];
                imaxs = new int[nb_data];
                for (int i = 0; i < nb_data; i++) {
                    int worst = starting_times[i];
                    for (int j = 0; j < nb_nodes; j++) {
                        rc[i][j] = count[i][j].getValue();
                        rs[i][j] = blockTasks[i][j].getStart().getValue();
                        worst = Math.max(worst, blockTasks[i][j].getEnd().getValue());
                    }
                    maxs[i] = worst - starting_times[i];
                    imaxs[i] = i;
                }
                sorter.sort(imaxs, nb_data, (a, b) -> maxs[a] - maxs[b]); // ascending: best first
                lim = 0;
            }

            @Override
            public void fixSomeVariables() throws ContradictionException {
                for (int i = 0; i < nb_data; i++) {
                    int ii = imaxs[i];
                    if (i == lim) {
                        int jStar = 0;
                        for (int j = 1; j < nb_nodes; j++) if (rc[ii][j] > rc[ii][jStar]) jStar = j;
                        if (rc[ii][jStar] > 0) count[ii][jStar].removeValue(rc[ii][jStar], this);
                    } else {
                        for (int j = 0; j < nb_nodes; j++) {
                            count[ii][j].instantiateTo(rc[ii][j], this);
                            blockTasks[ii][j].getStart().instantiateTo(rs[ii][j], this);
                        }
                    }
                }
            }

            @Override
            public void loadFromSolution(Solution solution) {
            }

            @Override
            public void restrictLess() {
                lim = (lim + 1) % nb_data;
            }
        };
    }

    private static INeighbor getNeighbor3(int nb_data, int nb_nodes, int[] starting_times, IntVar[][] count, Task[][] blockTasks) {
        return new INeighbor() {
            int[][] rc;
            int[][] rs;
            List<Integer> usedNodes;
            int node = 0;

            @Override
            public void recordSolution() {
                rc = new int[nb_data][nb_nodes];
                rs = new int[nb_data][nb_nodes];
                LinkedHashSet<Integer> nodes = new LinkedHashSet<>();
                for (int i = 0; i < nb_data; i++) {
                    for (int j = 0; j < nb_nodes; j++) {
                        rc[i][j] = count[i][j].getValue();
                        rs[i][j] = blockTasks[i][j].getStart().getValue();
                        if (rc[i][j] > 0) nodes.add(j);
                    }
                }
                usedNodes = new ArrayList<>(nodes);
                node = 0;
            }

            @Override
            public void fixSomeVariables() throws ContradictionException {
                int jTarget = usedNodes.get(node);
                for (int i = 0; i < nb_data; i++) {
                    if (rc[i][jTarget] > 0) {
                        // data i touches the targeted node: leave its whole
                        // placement free, but forbid the exact previous count
                        // on that node so the search has to actually change it
                        count[i][jTarget].removeValue(rc[i][jTarget], this);
                    } else {
                        for (int j = 0; j < nb_nodes; j++) {
                            count[i][j].instantiateTo(rc[i][j], this);
                            blockTasks[i][j].getStart().instantiateTo(rs[i][j], this);
                        }
                    }
                }
                node = (node + 1) % usedNodes.size();
            }

            @Override
            public void loadFromSolution(Solution solution) {
            }

            @Override
            public void restrictLess() {
            }
        };
    }

    private static INeighbor getNeighbor1bis(int nb_data, int nb_nodes, int[] starting_times, IntVar[][] count, Task[][] blockTasks) {
        return new INeighbor() {
            int[][] rc;
            int[][] rs;
            int[] maxs;
            int[] imaxs;
            int lim = 0;
            final ArraySort<?> sorter = new ArraySort<>(nb_data, false, true);

            @Override
            public void recordSolution() {
                rc = new int[nb_data][nb_nodes];
                rs = new int[nb_data][nb_nodes];
                maxs = new int[nb_data];
                imaxs = new int[nb_data];
                for (int i = 0; i < nb_data; i++) {
                    int worst = starting_times[i];
                    for (int j = 0; j < nb_nodes; j++) {
                        rc[i][j] = count[i][j].getValue();
                        rs[i][j] = blockTasks[i][j].getStart().getValue();
                        worst = Math.max(worst, blockTasks[i][j].getEnd().getValue());
                    }
                    maxs[i] = worst - starting_times[i];
                    imaxs[i] = i;
                }
                sorter.sort(imaxs, nb_data, (a, b) -> maxs[b] - maxs[a]);
                lim = 0;
            }

            @Override
            public void fixSomeVariables() throws ContradictionException {
                for (int i = 0; i < nb_data; i++) {
                    int ii = imaxs[i];
                    if (i != lim) {
                        for (int j = 0; j < nb_nodes; j++) {
                            count[ii][j].instantiateTo(rc[ii][j], this);
                            blockTasks[ii][j].getStart().instantiateTo(rs[ii][j], this);
                        }
                    }
                }
            }

            @Override
            public void loadFromSolution(Solution solution) {
            }

            @Override
            public void restrictLess() {
                lim = (lim + 1) % nb_data;
            }
        };
    }

    private static INeighbor getNeighbor2bis(int nb_data, int nb_nodes, int[] starting_times, IntVar[][] count, Task[][] blockTasks) {
        // Free-only counterpart of getNeighbor2 (best-performing data first).
        return new INeighbor() {
            int[][] rc;
            int[][] rs;
            int[] maxs;
            int[] imaxs;
            int lim = 0;
            final ArraySort<?> sorter = new ArraySort<>(nb_data, false, true);

            @Override
            public void recordSolution() {
                rc = new int[nb_data][nb_nodes];
                rs = new int[nb_data][nb_nodes];
                maxs = new int[nb_data];
                imaxs = new int[nb_data];
                for (int i = 0; i < nb_data; i++) {
                    int worst = starting_times[i];
                    for (int j = 0; j < nb_nodes; j++) {
                        rc[i][j] = count[i][j].getValue();
                        rs[i][j] = blockTasks[i][j].getStart().getValue();
                        worst = Math.max(worst, blockTasks[i][j].getEnd().getValue());
                    }
                    maxs[i] = worst - starting_times[i];
                    imaxs[i] = i;
                }
                sorter.sort(imaxs, nb_data, (a, b) -> maxs[a] - maxs[b]); // ascending: best first
                lim = 0;
            }

            @Override
            public void fixSomeVariables() throws ContradictionException {
                for (int i = 0; i < nb_data; i++) {
                    int ii = imaxs[i];
                    if (i != lim) {
                        for (int j = 0; j < nb_nodes; j++) {
                            count[ii][j].instantiateTo(rc[ii][j], this);
                            blockTasks[ii][j].getStart().instantiateTo(rs[ii][j], this);
                        }
                    }
                }
            }

            @Override
            public void loadFromSolution(Solution solution) {
            }

            @Override
            public void restrictLess() {
                lim = (lim + 1) % nb_data;
            }
        };
    }

    private static INeighbor getNeighbor3bis(int nb_data, int nb_nodes, int[] starting_times, IntVar[][] count, Task[][] blockTasks) {
        return new INeighbor() {
            int[][] rc;
            int[][] rs;
            List<Integer> usedNodes;
            int node = 0;

            @Override
            public void recordSolution() {
                rc = new int[nb_data][nb_nodes];
                rs = new int[nb_data][nb_nodes];
                LinkedHashSet<Integer> nodes = new LinkedHashSet<>();
                for (int i = 0; i < nb_data; i++) {
                    for (int j = 0; j < nb_nodes; j++) {
                        rc[i][j] = count[i][j].getValue();
                        rs[i][j] = blockTasks[i][j].getStart().getValue();
                        if (rc[i][j] > 0) nodes.add(j);
                    }
                }
                usedNodes = new ArrayList<>(nodes);
                node = 0;
            }

            @Override
            public void fixSomeVariables() throws ContradictionException {
                int jTarget = usedNodes.get(node);
                for (int i = 0; i < nb_data; i++) {
                    if (rc[i][jTarget] == 0) {
                        for (int j = 0; j < nb_nodes; j++) {
                            count[i][j].instantiateTo(rc[i][j], this);
                            blockTasks[i][j].getStart().instantiateTo(rs[i][j], this);
                        }
                    }
                    // else: data i touches the targeted node -- leave it free
                }
                node = (node + 1) % usedNodes.size();
            }

            @Override
            public void loadFromSolution(Solution solution) {
            }

            @Override
            public void restrictLess() {
            }
        };
    }

    private static INeighbor getNeighbor4bis(int nb_data, int nb_nodes, int[] starting_times, IntVar[][] count, Task[][] blockTasks) {
        return new INeighbor() {
            int[][] rc;
            int[][] rs;
            List<Integer> usedNodes;
            int node1 = 0;
            int node2 = 0;

            @Override
            public void recordSolution() {
                rc = new int[nb_data][nb_nodes];
                rs = new int[nb_data][nb_nodes];
                LinkedHashSet<Integer> nodes = new LinkedHashSet<>();
                for (int i = 0; i < nb_data; i++) {
                    for (int j = 0; j < nb_nodes; j++) {
                        rc[i][j] = count[i][j].getValue();
                        rs[i][j] = blockTasks[i][j].getStart().getValue();
                        if (rc[i][j] > 0) nodes.add(j);
                    }
                }
                usedNodes = new ArrayList<>(nodes);
                node1 = 0;
                node2 = 0;
            }

            @Override
            public void fixSomeVariables() throws ContradictionException {
                int j1 = usedNodes.get(node1);
                int j2 = usedNodes.get(node2);
                for (int i = 0; i < nb_data; i++) {
                    if (rc[i][j1] == 0 && rc[i][j2] == 0) {
                        for (int j = 0; j < nb_nodes; j++) {
                            count[i][j].instantiateTo(rc[i][j], this);
                            blockTasks[i][j].getStart().instantiateTo(rs[i][j], this);
                        }
                    }
                }
                node2 = (node2 + 1) % usedNodes.size();
                if (node2 == 0) {
                    node1 = (node1 + 1) % usedNodes.size();
                }
            }

            @Override
            public void loadFromSolution(Solution solution) {
            }

            @Override
            public void restrictLess() {
            }
        };
    }

    private static INeighbor getNeighbor4(int nb_data, int[][] works, int[] starting_times, IntVar[][] jobNodes, IntVar[][] jobStarts, IntVar[][] jobEnds) {
        return new INeighbor() {
            int[][] jn;
            int[][] sn;
            List<Integer> fixed = IntStream.range(0, nb_data).boxed().collect(Collectors.toList());
            Random rnd = new Random(42);
            int nbFixed;
            int round;

            @Override
            public void recordSolution() {
                jn = new int[nb_data][];
                sn = new int[nb_data][];
                for (int i = 0; i < nb_data; i++) {
                    jn[i] = new int[works[i].length];
                    sn[i] = new int[works[i].length];
                    for (int k = 0; k < works[i].length; k++) {
                        jn[i][k] = jobNodes[i][k].getValue();
                        sn[i][k] = jobStarts[i][k].getValue();
                    }
                }
                nbFixed = nb_data - 1;
                round = 1;
            }

            @Override
            public void fixSomeVariables() throws ContradictionException {
                Collections.shuffle(fixed, rnd);
                for (int i = 0; i < nbFixed; i++) {
                    for (int k = 0; k < works[i].length; k++) {
                        jobNodes[i][k].instantiateTo(jn[i][k], this);
                        jobStarts[i][k].instantiateTo(sn[i][k], this);
                    }
                }
                round++;
            }

            @Override
            public void loadFromSolution(Solution solution) {

            }

            @Override
            public void restrictLess() {
                if (round % 400 == 0) {
                    nbFixed--;
                }
            }
        };
    }

}