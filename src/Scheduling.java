
import org.chocosolver.memory.IStateInt;
import org.chocosolver.solver.Model;
import org.chocosolver.solver.Settings;
import org.chocosolver.solver.Solution;
import org.chocosolver.solver.Solver;
import org.chocosolver.solver.constraints.Constraint;
import org.chocosolver.solver.constraints.extension.Tuples;
import org.chocosolver.solver.constraints.nary.automata.FA.FiniteAutomaton;
import org.chocosolver.solver.constraints.nary.automata.FA.IAutomaton;
import org.chocosolver.solver.objective.OptimizationPolicy;
import org.chocosolver.solver.search.limits.FailCounter;
import org.chocosolver.solver.search.loop.lns.neighbors.*;
import org.chocosolver.solver.search.restart.GeometricalCutoff;
import org.chocosolver.solver.search.restart.InnerOuterCutoff;
import org.chocosolver.solver.search.restart.LubyCutoff;
import org.chocosolver.solver.search.restart.Restarter;
import org.chocosolver.solver.search.strategy.BlackBoxConfigurator;
import org.chocosolver.solver.search.strategy.Search;
import org.chocosolver.solver.search.strategy.assignments.DecisionOperatorFactory;
import org.chocosolver.solver.search.strategy.decision.Decision;
import org.chocosolver.solver.search.strategy.selectors.values.*;
import org.chocosolver.solver.search.strategy.selectors.values.IntDomainMin;
import org.chocosolver.solver.search.strategy.selectors.values.IntValueSelector;
import org.chocosolver.solver.search.strategy.selectors.variables.*;
import org.chocosolver.solver.search.strategy.strategy.*;
import org.chocosolver.solver.search.strategy.strategy.AbstractStrategy;
import org.chocosolver.solver.search.strategy.strategy.LastConflict;
import org.chocosolver.solver.search.strategy.strategy.MetaStrategy;
import org.chocosolver.solver.search.strategy.strategy.RoundRobin;
import org.chocosolver.solver.variables.BoolVar;
import org.chocosolver.solver.variables.IntVar;
import org.chocosolver.solver.variables.OptionalTask;
import org.chocosolver.solver.variables.Task;
import org.chocosolver.util.bandit.Policy;
import org.chocosolver.util.sort.ArraySort;
import org.chocosolver.util.tools.ArrayUtils;

import java.io.FileWriter;
import java.util.*;
import java.util.Random;

import static org.chocosolver.solver.search.strategy.Search.minDomLBSearch;
import static org.chocosolver.solver.search.strategy.Search.roundRobinSearch;

public class Scheduling {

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

    public static void writeNodeConfigCSV(List<Main.NodeConfig> nodes, String path) throws Exception {
        FileWriter writer = new FileWriter(path);

        // header
        writer.write("bandwidth,computation_nodes,energy_consumption\n");

        // rows
        for (Main.NodeConfig n : nodes) {
            writer.write(
                    n.bandwidth + "," +
                            n.computationNodes + "," +
                            n.energyConsumption + "\n"
            );
        }

        writer.close();
    }

    public static void writeTransferConfigCSV(List<SchedulingWithDiffN.TransferConfig> transfers, String path) throws Exception {
        FileWriter writer = new FileWriter(path);

        // header
        writer.write("job_index,start_time,end_time,node_index\n");

        // rows
        for (SchedulingWithDiffN.TransferConfig t : transfers) {
            writer.write(
                    t.jobIndex + "," +
                            t.startTime + "," +
                            t.endTime + "," +
                            t.nodeIndex + "\n"
            );
        }

        writer.close();
    }

    public static SchedulingResult runScheduler(int nb_nodes, int nb_data, int[] data_sizes, int[][] works, int[] jobs_type, int[] bandwidths, double[] cpus, int[] starting_times,
                                                Model[] models, int pos, boolean solve) {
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


        int makespan = (int) Math.min(makespanLong, Integer.MAX_VALUE);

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
        Model model = new Model("Bag of Tasks Scheduling (Java)",
                Settings.dev()
                        .setLCG(false)
                        .setWarnUser(true));

        // Arrays for transfer tasks and heights
        Task[][] transferTasks = new Task[nb_nodes][nb_data];
        IntVar[][] transferHeights = new IntVar[nb_nodes][nb_data];

        //List<Job> jobs = new ArrayList<>();
        //for(int i = 0; i < nb_data; i++) {
        //    jobs.add(new Job(model.intVar(0, makespan), model.intVar(0, makespan)));
        //}

        // For storing work tasks
        List<Main.WorkEntry> workTasks = new ArrayList<>();

        // Create transfer tasks: one per (node, data)
        for (int j = 0; j < nb_nodes; j++) {
            for (int i = 0; i < nb_data; i++) {

                IntVar s = model.intVar("start_transfer_d" + i + "_n" + j, starting_times[i], makespan);
                int d = (int) Math.ceil((double) data_sizes[i] / (double) bandwidths[j]);
                IntVar durationVar = model.intVar(d);
                IntVar end = model.intVar("end_transfer_d" + i + "_n" + j, starting_times[i] + d, makespan);
                BoolVar h = model.boolVar("height_transfer_d" + i + "_n" + j);
                Task t = new Task(s, durationVar, end);
                //Task t = new OptionalTask(s, durationVar, end, h);
                transferTasks[j][i] = t;
                transferHeights[j][i] = h;
            }
        }

        // Create work tasks: for each node, each data, each wor
        for (int j = 0; j < nb_nodes; j++) {
            for (int i = 0; i < nb_data; i++) {
                int[] wl = works[i];
                for (int k = 0; k < wl.length; k++) {
                    int w = wl[k];
                    IntVar s = model.intVar("start_work_d" + i + "_w" + k + "_n" + j, starting_times[i], makespan);
                    int d = (int) ((int) w * cpus[j]);
                    IntVar durationVar = model.intVar(d);
                    IntVar end = model.intVar("end_work_d" + i + "_w" + k + "_n" + j, starting_times[i] + d, makespan);
                    BoolVar h = model.boolVar("height_work_d" + i + "_w" + k + "_n" + j);
                    Task t = new Task(s, durationVar, end);
                    //Task t = new OptionalTask(s, durationVar, end, h);
                    workTasks.add(new Main.WorkEntry(t, i, j, k, h));
                }
            }
        }

        // ----- CONSTRAINTS -----
        // Cumulative constraints for transfers on each node (capacity = 1)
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


        // At least one transfer per data (sum over nodes heights[j][i] >= 1)
        for (int i = 0; i < nb_data; i++) {
            IntVar[] arr = new IntVar[nb_nodes];
            for (int j = 0; j < nb_nodes; j++) arr[j] = transferHeights[j][i];
            model.sum(arr, ">=", 1).post();
        }

        final boolean REGULAR_CONSTRAINT = false;
        // A work can start only after the corresponding transfer is finished on that node,
        // and only if the transfer happened (height)
        for (Main.WorkEntry we : workTasks) {
            Task wt = we.task;
            int i = we.dataIndex;
            int j = we.nodeIndex;
            IntVar h = we.height;
            // wt.getStart() and transferTasks[j][i].getEnd() are IntVar
            //IntVar t_start_time = model.intVar(0,makespan);
            //model.times(wt.getStart(), h, t_start_time).post();
            model.arithm(wt.getStart(), ">=", transferTasks[j][i].getEnd()).post();
            if (!REGULAR_CONSTRAINT) {
                model.arithm(h, "<=", transferHeights[j][i]).post();
            }
        }
        if (!REGULAR_CONSTRAINT) {
            // if a transfer happens, then at least one work must happen on that node for that data
            for (int j = 0; j < nb_nodes; j++) {
                for (int i = 0; i < nb_data; i++) {
                    List<IntVar> workHeightsForDataNode = new ArrayList<>();
                    for (Main.WorkEntry we : workTasks) {
                        if (we.dataIndex == i && we.nodeIndex == j) {
                            workHeightsForDataNode.add(we.height);
                        }
                    }
                    if (!workHeightsForDataNode.isEmpty()) {
                        IntVar[] whArr = workHeightsForDataNode.toArray(new IntVar[0]);
                        model.max(transferHeights[j][i], whArr).post();
                    }
                }
            }
        }

        // Cumulative constraint on nodes for works (capacity = 1)
        for (int j = 0; j < nb_nodes; j++) {
            // collect tasks and heights for works whose nodeIndex == j
            List<Task> tlist = new ArrayList<>();
            List<IntVar> hlist = new ArrayList<>();
            for (Main.WorkEntry we : workTasks) {
                if (we.nodeIndex == j) {
                    tlist.add(we.task);
                    hlist.add(we.height);
                }
            }
            if (!tlist.isEmpty()) {
                Task[] tArr = tlist.toArray(new Task[0]);
                IntVar[] hArr = hlist.toArray(new IntVar[0]);
                model.cumulative(tArr, hArr, model.intVar(1)).post();
            }
        }

        // break symmetries: if two tasks are processed on the same node, enforce an order on their start times
        if (REGULAR_CONSTRAINT) {
            String pattern = "(0*)|(10*1+0*)";
            IAutomaton auto = new FiniteAutomaton(pattern, 0, 1);
            for (int i1 = 0; i1 < nb_data; i1++) {
                for (int j = 0; j < nb_nodes; j++) {
                    IntVar[] heightsForDataNode = new IntVar[works[i1].length + 1];
                    heightsForDataNode[0] = transferHeights[j][i1];
                    for (Main.WorkEntry we : workTasks) {
                        if (we.dataIndex == i1 && we.nodeIndex == j) {
                            heightsForDataNode[we.workIndex + 1] = we.height;
                        }
                    }
                    if (model.getSettings().isLCG()) {
                        model.regularDec(heightsForDataNode, auto);
                    } else {
                        model.regular(heightsForDataNode, auto).post();
                    }
                }
            }
        }

        // Each work must be done exactly once (sum of heights for a given (data i, work k) across nodes == 1)
        IntVar[][] dataJob = new IntVar[nb_data][];
        for (int i = 0; i < nb_data; i++) {
            int nbWorksForData = works[i].length;
            dataJob[i] = new IntVar[nbWorksForData];
            for (int k = 0; k < nbWorksForData; k++) {
                List<BoolVar> hs = new ArrayList<>();
                for (Main.WorkEntry we : workTasks) {
                    if (we.dataIndex == i && we.workIndex == k) hs.add(we.height.asBoolVar());
                }
                dataJob[i][k] = model.intVar("J" + k + "_D" + i, 0, nb_nodes);
                model.boolsIntChanneling(hs.toArray(new BoolVar[0]), dataJob[i][k], 0).post();
                /*if (!hs.isEmpty()) {
                    IntVar[] hsArr = hs.toArray(new IntVar[0]);
                    model.sum(hsArr, "=", 1).post();
                }*/
            }
            //model.nValues(dataJob[i], model.intVar("count", 1, 4)).post();
        }

        //the 1st work start directly after the transfer ends
        //for(int j = 0; j < nb_nodes; j++) {
        //    for (int i = 0; i < nb_data; i++) {
        //        IntVar[] hs = new IntVar[];
        //        List<IntVar> all_work_of_data_on_node = new ArrayList<>();
        //        for (Main.WorkEntry we : workTasks) {
        //            if (we.dataIndex == i && we.nodeIndex == j) {
        //                IntVar end_task = model.intVar(0, makespan);
        //                model.times(we.task.getStart(), we.height)
        //                all_work_of_data_on_node.add(we.task.getStart());
        //            }
        //            IntVar fst_task = model.intVar(0, makespan);
        //            IntVar[] start_task = all_work_of_data_on_node.toArray(new IntVar[0]);
        //            model.min(start_task, "=", fst_task);
        //        }
        //    }
        //    for (Main.WorkEntry we : workTasks) {
        //        if (we.nodeIndex == j) {
        //        }
        //    }
        //}

        // ----- OBJECTIVE Make span-----
        //makespan var and ensure it's >= all end
        boolean makespan_obj = false;
        final IntVar[] objectives = new IntVar[2];
        if (makespan_obj) {
            IntVar makespanVar = model.intVar("makespan", 0, makespan);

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
            model.setObjective(false, makespanVar); // false => MINIMIZE (see Choco API)
        } else {
            //IntVar[] all_flow_time = new IntVar[workTasks.size()];
            //int k = 0;
            //for (Main.WorkEntry we : workTasks) {
            //    int val = starting_times[we.dataIndex] *(-1);
            //    IntVar start_time = model.intVar(val);
            //    IntVar end_time = model.intVar(0, makespan);
            //    model.times(we.height, we.task.getEnd(),end_time).post();
            //    IntVar[] to_sum = new IntVar[2];
            //    to_sum[0] = start_time;
            //    to_sum[1] = end_time;
            //    IntVar task_flow = model.intVar(0, makespan);
            //    model.sum(to_sum, "=",task_flow ).post();
            //    all_flow_time[k] =  task_flow;
            //    k++;
            //
            //}
            IntVar[][] all_end_times = new IntVar[nb_data][];

            for (int i = 0; i < nb_data; i++) {
                all_end_times[i] = new IntVar[works[i].length * nb_nodes];
            }
            IntVar[] all_flow_time = new IntVar[nb_data];
            for (int i = 0; i < nb_data; i++) {
                int k = 0;
                for (Main.WorkEntry we : workTasks) {
                    if (we.dataIndex == i) {
                        IntVar tmp_end = model.intVar(0, makespan);
                        model.impXrelYC(we.task.getEnd(), "=", tmp_end, 0, we.height.asBoolVar());
                        model.impXrelC(tmp_end, "=", 0, we.height.asBoolVar().not());
                        all_end_times[i][k] = tmp_end;
                        k++;
                    }
                }
                IntVar end_time = model.intVar(0, makespan);
                model.max(end_time, all_end_times[i]).post();
                //IntVar flow = model.intVar(0, makespan);
                //model.arithm(end_time, "-", flow, "=", starting_times[i]).post();
                IntVar flow = model.intView(1, end_time, -starting_times[i]);
                all_flow_time[i] = flow;
            }

            //model.max(maxFlowTime, all_flow_time).post();
            IntVar maxFlowTime = model.intVar("max_flow_time", 0, 999_999);
            model.max(maxFlowTime, all_flow_time).post();
            IntVar sumFlowTime = model.intVar("sum_flow_time", 0, 999_999);
            model.sum(all_flow_time, "=", sumFlowTime).post();
            model.setObjective(false, maxFlowTime);
            objectives[0] = sumFlowTime;
            objectives[1] = maxFlowTime;
        }


        // ----- OBJECTIVE max Flow time -----
        //IntVar[][] all_flow_time = new IntVar[nb_data][];
        //for (int i = 0; i < nb_data; i++) {all_end_times[i] = new IntVar[works[i].length*nb_nodes];}
        //IntVar[] all_flows = new IntVar[nb_data];
        //for (int i = 0; i < nb_data; i++) {
        //    IntVar start_time = model.intVar(starting_times[i]*(-1));
        //    int k = 0;
        //    for (Main.WorkEntry we : workTasks) {
        //        if (we.dataIndex == i) {
        //            IntVar tmp_end = model.intVar(0, makespan);
        //            //IntVar J = model.intVar(1);
        //            model.times(we.height, we.task.getEnd(),tmp_end).post();
        //            all_end_times[i][k] =  tmp_end;
        //            k++;
        //        }
        //    }
        //    IntVar end_time = model.intVar(0,makespan);
        //    model.max(end_time, all_end_times[i]).post();
        //    IntVar flow = model.intVar(0, makespan);
        //    IntVar[] to_sum = new IntVar[2];
        //    to_sum[0] = start_time;
        //    to_sum[1] = end_time;
        //    model.sum(to_sum,"=",flow).post();
        //    all_flows[i] = flow;
        //}


        //----- SOLVER -----
        Solver solver = model.getSolver();
        //solver.showShortStatistics();
        //solver.limitTime("600s");

        List<TransferConfig> transfersList = new ArrayList<>();
        List<WorkConfig> worksList = new ArrayList<>();

        List<IntVar> vars = new ArrayList<>();

        for (int j = 0; j < nb_nodes; j++) {
            for (int i = 0; i < nb_data; i++) {
                vars.add(transferHeights[j][i]);
                vars.add(transferTasks[j][i].getStart());
            }
        }
        for (Main.WorkEntry we : workTasks) {
            vars.add(we.height);
            vars.add(we.task.getStart());
        }

        model.displayVariableOccurrences();
        model.displayPropagatorOccurrences();

        /*solver.setSearch(
                Search.minDomLBSearch(vars.toArray(new IntVar[0])),
                Search.minDomLBSearch(model.retrieveIntVars(true)));
        solver.setSearch(Search.lastConflict(solver.getSearch()));
         */
        // first branch on transfer heights, then start
        IntVar[][][] workHeights = new IntVar[nb_nodes][nb_data][];
        IntVar[][][] workStarts = new IntVar[nb_nodes][nb_data][];
        IntVar[][][] workEnds = new IntVar[nb_nodes][nb_data][];
        for (int j = 0; j < nb_nodes; j++) {
            for (int i = 0; i < nb_data; i++) {
                List<IntVar> workHeightsForDataNode = new ArrayList<>();
                List<IntVar> workStartsForDataNode = new ArrayList<>();
                List<IntVar> workEndsForDataNode = new ArrayList<>();
                for (Main.WorkEntry we : workTasks) {
                    if (we.dataIndex == i && we.nodeIndex == j) {
                        workHeightsForDataNode.add(we.height);
                        workStartsForDataNode.add(we.task.getStart());
                        workEndsForDataNode.add(we.task.getEnd());
                    }
                }
                workHeights[j][i] = workHeightsForDataNode.toArray(IntVar[]::new);
                workStarts[j][i] = workStartsForDataNode.toArray(IntVar[]::new);
                workEnds[j][i] = workEndsForDataNode.toArray(IntVar[]::new);
            }
        }
        //*
        model.addAsGroup("th", ArrayUtils.flatten(transferHeights));
        model.addAsGroup("ts", Arrays.stream(transferTasks).map(ts -> Arrays.stream(ts).map(Task::getStart).toArray(IntVar[]::new)).flatMap(Arrays::stream).toArray(IntVar[]::new));
        model.addAsGroup("wh", ArrayUtils.flatten(workHeights));
        model.addAsGroup("ws", Arrays.stream(workStarts).map(ts -> Arrays.stream(ts).map(arr -> Arrays.stream(arr).toArray(IntVar[]::new)).flatMap(Arrays::stream).toArray(IntVar[]::new)).flatMap(Arrays::stream).toArray(IntVar[]::new));

        IntVar[] decisionVars = vars.toArray(new IntVar[0]);
        BlackBoxConfigurator bb = BlackBoxConfigurator.init();
        // variable selection
        bb.setIntVarStrategy(vs -> roundRobinSearch(decisionVars))
                .setRestartPolicy(s -> new Restarter(
                        new InnerOuterCutoff(600, 1.01, 1.01),
                        c -> s.getFailCount() >= c, 50_000, true))
                .setNogoodOnRestart(false)
                .setRestartOnSolution(false)
                .setRefinedPartialAssignmentGeneration(true)
                .setExcludeObjective(true)
                .setExcludeViews(false);
        bb.make(model);
        /*solver.setSearch(new FailureDirectedSearch(
                ArrayUtils.append(Arrays.stream(transferTasks).map(ts -> Arrays.stream(ts).map(Task::getStart).toArray(IntVar[]::new)).flatMap(Arrays::stream).toArray(IntVar[]::new),
                        Arrays.stream(workStarts).map(ts -> Arrays.stream(ts).map(arr -> Arrays.stream(arr).toArray(IntVar[]::new)).flatMap(Arrays::stream).toArray(IntVar[]::new)).flatMap(Arrays::stream).toArray(IntVar[]::new))
        ));*/
        /*/
        Random rnd = new Random();
        solver.setSearch(new AbstractStrategy<IntVar>() {
                             private boolean init;
                             private int[] didx;
                             private int[] bidx;
                             private int[] cidx;
                             private IStateInt di;
                             //private IStateInt ni;
                             private IStateInt ki;

                             private void sort() {
                                 ArraySort<?> sorter = new ArraySort<>(nb_data, false, true);
                                 didx = ArrayUtils.array(0, nb_data - 1);
                                 sorter.sort(didx, nb_data, (i, j) -> data_sizes[j] - data_sizes[i]);
                                 sorter = new ArraySort<>(nb_nodes, false, true);
                                 bidx = ArrayUtils.array(0, nb_nodes - 1);
                                 sorter.sort(bidx, nb_nodes, (i, j) -> bandwidths[j] - bandwidths[i]);
                                 cidx = ArrayUtils.array(0, nb_nodes - 1);
                                 sorter.sort(cidx, nb_nodes, (i, j) -> (int) ((cpus[j] - cpus[i]) * 1000));
                                 di = transferHeights[0][0].getModel().getEnvironment().makeInt();
                                 //ni = transferHeights[0][0].getModel().getEnvironment().makeInt();
                                 ki = transferHeights[0][0].getModel().getEnvironment().makeInt();
                             }


                             @Override
                             public Decision<IntVar> getDecision() {
                                 if (!init) {
                                     init = true;
                                     sort();
                                 }
                                 // choisir la data la + grande non transférée
                                 int idData = di.get();
                                 int idJob = ki.get();
                                 if (idData == nb_data) return null;
                                 idData = didx[idData];
                                 if (dataJob[idData][idJob].isInstantiated()) {
                                     int idNode = dataJob[idData][idJob].getValue();
                                     if (!transferTasks[idNode][idData].getStart().isInstantiated()) {
                                         return solver.getDecisionPath().makeIntDecision(transferTasks[idNode][idData].getStart(),
                                                 DecisionOperatorFactory.makeIntEq(), transferTasks[idNode][idData].getStart().getLB());
                                     }
                                     if (!workStarts[idNode][idData][idJob].isInstantiated()) {
                                         return solver.getDecisionPath().makeIntDecision(workStarts[idNode][idData][idJob],
                                                 DecisionOperatorFactory.makeIntEq(), workStarts[idNode][idData][idJob].getLB());
                                     }
                                 }
                                 int i = 0;
                                 boolean found = false;
                                 for (; i < nb_data; i++) {
                                     idData = didx[i];
                                     int k = nextJob(idData, dataJob);
                                     //nbTransfered(i, nb_nodes, transferHeights);
                                     if (k > -1) {
                                         idJob = k;
                                         di.set(i);
                                         ki.set(k);
                                         found = true;
                                         break;
                                     }
                                 }
                                 if (!found) {
                                     di.set(nb_data);
                                     return null;
                                 }
                                 // rechercher le noeud pour executer le job k, le + rapide pour le transfert
                                 int[] order = bidx;
                                 if (jobs_type[idData] == 1) { // ou le plus efficace pour l'execution
                                     order = cidx;
                                 }
                                 int bestNode = -1;
                                 int smallestStart = Integer.MAX_VALUE;
                                 int k = 0;
                                 while (k < nb_nodes) {
                                     int idNode = order[k];
                                     if (!dataJob[idData][idJob].isInstantiated() && dataJob[idData][idJob].contains(idNode)) {
                                         if (rnd.nextDouble() < 0.05) {
                                             bestNode = idNode;
                                             smallestStart = workStarts[idNode][idData][idJob].getLB();
                                         }
                                     }
                                     k++;
                                 }
                                 //System.out.printf("Le job %d de Data %d va sur le noeud %d\n", idJob, idData, idNode);
                                 //System.out.printf("%s set to %d\n", dataJob[idData][idJob], idNode);
                                 return solver.getDecisionPath().makeIntDecision(dataJob[idData][idJob], DecisionOperatorFactory.makeIntEq(), bestNode);
                             }
                         },
                Search.inputOrderLBSearch(ArrayUtils.flatten(workHeights)),
                //Search.greedySearch(
                Search.inputOrderLBSearch(Arrays.stream(transferTasks).map(ts -> Arrays.stream(ts).map(Task::getStart).toArray(IntVar[]::new)).flatMap(Arrays::stream).toArray(IntVar[]::new))
                //)
                ,
                //Search.greedySearch(
                Search.inputOrderLBSearch(ArrayUtils.flatten(workStarts)) //)
        );
        //*/

        solver.limitTime("600s");
        //solver.showDecisions(() -> "" + model.getEnvironment().getWorldIndex());
        //solver.showRestarts(()->"R:"+model.getEnvironment().getWorldIndex());
        boolean[] found = {false};
        solver.onSolution(() -> {

            found[0] = true;

            transfersList.clear();
            worksList.clear();

            for (int j = 0; j < nb_nodes && true; j++) {
                System.out.printf("\tsection Node %d\n", j);
                for (int i = 0; i < nb_data; i++) {
                    if (transferHeights[j][i].getValue() == 1) {
                        //System.out.println("  Data " + i + " transferred to " + j + " at " + transferTasks[j][i].getStart().getValue() + " (dur: " + transferTasks[j][i].getDuration().getValue() + ")");
                        System.out.printf("\t\tData %d : done, %d, %d\n", i, transferTasks[j][i].getStart().getValue(), transferTasks[j][i].getEnd().getValue());
                        int[] wl = works[i];
                        for (int k = 0; k < wl.length; k++) {
                            if (workHeights[j][i][k].isInstantiatedTo(1)) {
                                //System.out.printf("     Job %d from %d executed at %d (dur: %d) on node %d\n",
                                //        k, i, jobStarts[i][k].getValue(), jobDurations[i][k].getValue(), j);
                                System.out.printf("\t\tJob %d-%d : active, %d, %d\n", i, k, workStarts[j][i][k].getValue(), workEnds[j][i][k].getValue());
                            }
                        }

                        TransferConfig tmp_transfer = new TransferConfig(i, transferTasks[j][i].getStart().getValue(), transferTasks[j][i].getEnd().getValue(), j);
                        transfersList.add(tmp_transfer);
                    }
                }

                for (Main.WorkEntry we : workTasks) {
                    if (we.nodeIndex == j && we.height.getValue() == 1) {
                        //System.out.println("  Work " + we.workIndex + " of Data " + we.dataIndex+ " processed from " + we.task.getStart() + " to " + we.task.getDuration());

                        WorkConfig tmp_work = new WorkConfig(we.workIndex, we.dataIndex, we.task.getStart().getValue(), we.task.getEnd().getValue(), j);
                        worksList.add(tmp_work);
                    }

                }
            }
            System.out.printf("M0:%d;%d;%.2f;%d\n",
                    objectives[0].getValue(), objectives[1].getValue(), solver.getTimeCount(), solver.getSolutionCount());
        });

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


    public static IntStrategy splitMid(IntVar... vars) {
        return Search.intVarSearch(new Largest(), new IntDomainMiddle(true), DecisionOperatorFactory.makeIntSplit(), vars);
    }

    /**
     * Look for the next unscheduled job of data
     */
    public static int nextJob(int data, IntVar[][] jobData) {
        int k = 0;
        while (k < jobData[data].length) {
            if (!jobData[data][k].isInstantiated()) {
                return k;
            }
            k++;
        }
        return -1;
    }


    public static AbstractStrategy<IntVar> roundRobinSearch(IntVar... vars) {
        Model model = vars[0].getModel();
        long seed = 0;
        //model.getSeed();
        int flushThr = 15;
        MetaStrategy[] metaStrategies = new MetaStrategy[]{
                new LastConflict<>(model, RoundRobin.NULL_STRATEGY, 1),
                new LastConflict<>(model, RoundRobin.NULL_STRATEGY, 0),
                new LastConflict<>(model, RoundRobin.NULL_STRATEGY, 2),
                //new ConflictOrderingSearch<>(model, RoundRobin.NULL_STRATEGY),
        };
        VariableSelector[] variableSelectors = new VariableSelector[]{
                new DomOverWDegRef<>(vars, seed, flushThr),
                new DomOverWDeg<>(vars, seed, flushThr)
                //new RoundRobinGroup<>(model, seed)
                //new PickOnDom<>(vars, flushThr),
                //new FailureBased<>(vars, seed, 4),
                //new FailureBased<>(vars, seed, 2)
        };
        IntValueSelector[] valueSelectors = new IntValueSelector[]{
                new IntDomainMin()//,
                //new IntDomainMax()//,
                //new IntDomainSticky(vars, new IntDomainMin(), (v,i) -> true)//,
                //new IntDomainRandom(seed),
                //new IntDomainRandom(seed + 1001)
        };

        List<int[]> combinations = new ArrayList<>();
        //combinations.add(new int[]{0, 0, 0});
        //combinations.add(new int[]{1, 0, 0});
        //combinations.add(new int[]{2, 0, 0});
//         then all other combinations
        for (int k = 0; k < metaStrategies.length; k++) {
            for (int j = 0; j < variableSelectors.length; j++) {
                for (int i = 0; i < valueSelectors.length; i++) {
                    combinations.add(new int[]{i, j, k});
                }
            }
        }
        return new RoundRobin(vars, metaStrategies, variableSelectors, valueSelectors,
                combinations,
                () -> model.getSolver().getSolutionCount() == 0,
                () -> true, //model.getSolver().getRestartCount() % 18 < 14,
                () -> false,
                new Policy.NextModuloN(combinations.size()),
                (s, a) -> 0.);
    }
}

// 1) Build prioritized decision var list: all transfer heights, all work heights, then makespan
// List<IntVar> dv = new ArrayList<>();
// for(int j = 0; j < nb_nodes; j++) for (int i = 0; i < nb_data; i++) dv.add(transferHeights[j][i]);
// for (WorkEntry we : workTasks) dv.add(we.height);
// dv.add(makespanVar);
// IntVar[] searchVars = dv.toArray(new IntVar[0]);

// 2) Set a concrete search strategy (branch on binary placement vars first).
//    minDomLBSearch is a good general-purpose heuristic (min domain, choose LB).
//solver.setSearch(minDomLBSearch(endsArr));


//solver.clearLimits(); // remove any previous limit
//solver.limitTime("300s");

// 4) Call the optimization routine that searches for an optimum.
//findOptimalSolution(objective, Model.MINIMIZE)


// SOLVER & strategy: branch first on binary placement vars (heights), then on makespan
// 1) Build prioritized decision var list: all transfer heights, all work heights, then makespan
//List<IntVar> dv = new ArrayList<>();
//for(int j = 0; j < nb_nodes; j++) for (int i = 0; i < nb_data; i++) dv.add(transferHeights[j][i]);
//for (Main.WorkEntry we : workTasks) dv.add(we.height);
//dv.add(maxFlowTime);
//List<IntVar> vars = new ArrayList<>();//IntVar[] vars = new IntVar[workTasks.size()+];
//int index = 0;
//for (Main.WorkEntry we : workTasks) {
//    IntVar tmp = model.intVar(0, we.task.getEnd().getUB());
//    model.times(we.task.getStart(), we.height, tmp).post();
//    vars.add(tmp);
//    index++;
// //}

//for (int j = 0; j < nb_nodes; j++) {
//    for(int i=0; i< nb_data; i++){
//        IntVar tmp = model.intVar(0, transferTasks[j][i].getEnd().getUB());
//        model.times(transferTasks[j][i].getStart(), transferHeights[j][i], tmp).post();
//        vars.add(tmp);
//        //vars.add(transferTasks[j][i].getStart());
//    }
//}
//for(int j = 0; j < nb_nodes; j++) for (int i = 0; i < nb_data; i++) vars.add(transferHeights[j][i]);
//for(int j = 0; j < nb_nodes; j++) for (int i = 0; i < nb_data; i++) vars.add(transferHeights[j][i]);
//vars.add(maxFlowTime);
// 2) Set a concrete search strategy (branch on binary placement vars first). minDomLBSearch is a good general-purpose heuristic (min domain, choose LB).
//IntVar[] searchVars = vars.toArray(new IntVar[0]);
//solver.setSearch(minDomLBSearch(searchVars));
