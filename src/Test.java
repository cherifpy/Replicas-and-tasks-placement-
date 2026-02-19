import org.chocosolver.solver.Model;
import org.chocosolver.solver.Solver;
import org.chocosolver.solver.variables.IntVar;
import org.chocosolver.solver.variables.Task;

import java.io.FileWriter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

import static org.chocosolver.solver.search.strategy.Search.minDomLBSearch;

public class Test {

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

    public static void writeTransferConfigCSV(List<Scheduling.TransferConfig> transfers, String path) throws Exception {
        FileWriter writer = new FileWriter(path);

        // header
        writer.write("job_index,start_time,end_time,node_index\n");

        // rows
        for (Scheduling.TransferConfig t : transfers) {
            writer.write(
                    t.jobIndex + "," +
                            t.startTime + "," +
                            t.endTime + "," +
                            t.nodeIndex + "\n"
            );
        }

        writer.close();
    }

    public static SchedulingResult runScheduler(int nb_nodes, int nb_data, int[] data_sizes, int[][] works, int[] bandwidths, double[] cpus, int[] starting_times) {
        final int CPU_UNIT = 1; // to scale cpu speeds
        // compute an upper bound on makespan (same idea as python)
        long makespanLong = 0;

        long sumData = 0;
        for (int s : data_sizes) sumData += s;

        int minBandwidth = Integer.MAX_VALUE;
        for (int b : bandwidths) if (b < minBandwidth) minBandwidth = b;
        System.err.println("minBandwidth="+minBandwidth);
        makespanLong = sumData / Math.max(1, minBandwidth);

        long totalWork = 0;
        for (int[] wl : works) for (int w : wl) totalWork += w;

        double maxCpu = 0;
        for (double c : cpus) if (c > maxCpu) maxCpu = c;

        int maxStartingTime = 0;
        for (int s: starting_times) if (s > maxStartingTime) maxStartingTime = s;

        makespanLong += maxStartingTime;
        makespanLong += totalWork * CPU_UNIT * Math.max(1, maxCpu);
        //makespanLong *= 2;


        int makespan = (int) Math.min(makespanLong, Integer.MAX_VALUE);

        System.out.println("Computed makespan upper bound: " + makespan);
        // print inputs (summary)
        System.out.println("DATA");
        for (int i = 0; i < nb_data; i++) {
            System.out.println(" Data " + i + ": size=" + data_sizes[i] + " MB, works=" + Arrays.toString(works[i]));
        }
        System.out.println("NODES");
        for (int j = 0; j < nb_nodes; j++) {
            System.out.println(" Node " + j + ": bandwidth=" + bandwidths[j] + " MB/s, cpu=" + cpus[j] + " units/s");
        }

        // ----- MODEL -----
        Model model = new Model("Bag of Tasks Scheduling (Java)");

        // Arrays for transfer tasks and heights
        Task[][] transferTasks = new Task[nb_nodes][nb_data];
        IntVar[][] transferHeights = new IntVar[nb_nodes][nb_data];

        // For storing work tasks
        List<Main.WorkEntry> workTasks = new ArrayList<>();

        // Create transfer tasks: one per (node, data)
        for (int j = 0; j < nb_nodes; j++) {
            for (int i = 0; i < nb_data; i++) {

                IntVar s = model.intVar("start_transfer_d" + i + "_n" + j, starting_times[i], makespan);
                int d = (int) Math.ceil((double) data_sizes[i] / (double) bandwidths[j]);
                IntVar durationVar = model.intVar(d);
                IntVar end = model.intVar("end_transfer_d" + i + "_n" + j, starting_times[i], makespan);
                Task t = new Task(s, durationVar, end);
                IntVar h = model.intVar("height_transfer_d" + i + "_n" + j, 0, 1);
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
                    IntVar end = model.intVar("end_work_d" + i + "_w" + k + "_n" + j, starting_times[i], makespan);
                    Task t = new Task(s, durationVar, end);
                    IntVar h = model.intVar("height_work_d" + i + "_w" + k + "_n" + j, 0, 1);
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

        // A work can start only after the corresponding transfer is finished on that node,
        // and only if the transfer happened (height)
        for (Main.WorkEntry we : workTasks) {
            Task wt = we.task;
            int i = we.dataIndex;
            int j = we.nodeIndex;
            IntVar h = we.height;
            // wt.getStart() and transferTasks[j][i].getEnd() are IntVar
            model.arithm(wt.getStart(), ">=", transferTasks[j][i].getEnd()).post();
            model.arithm(h, "<=", transferHeights[j][i]).post();
        }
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

        // Each work must be done exactly once (sum of heights for a given (data i, work k) across nodes == 1)
        for (int i = 0; i < nb_data; i++) {
            int nbWorksForData = works[i].length;
            for (int k = 0; k < nbWorksForData; k++) {
                List<IntVar> hs = new ArrayList<>();
                for (Main.WorkEntry we : workTasks) {
                    if (we.dataIndex == i && we.workIndex == k) hs.add(we.height);
                }
                if (!hs.isEmpty()) {
                    IntVar[] hsArr = hs.toArray(new IntVar[0]);
                    model.sum(hsArr, "=", 1).post();
                }
            }
        }

        // ----- OBJECTIVE Make span-----
        // makespan var and ensure it's >= all ends
        //IntVar makespanVar = model.intVar("makespan", 0, makespan);
        // collect all work ends
        //IntVar[] endsArr = new IntVar[workTasks.size()];
        //int index = 0;
        //for (Main.WorkEntry we : workTasks) {
        //    endsArr[index] = model.intVar(0, we.task.getEnd().getUB());
        //    model.times(we.task.getEnd(), we.height, endsArr[index]).post();
        //    index++;
        //}
        //
        //// model.max(makespanVar, endsArr).post(); -- post max constraint between makespanVar and all ends
        //model.max(makespanVar, endsArr).post();
        //// minimize makespan
        //model.setObjective(false, makespanVar); // false => MINIMIZE (see Choco API)

        // ----- OBJECTIVE max Flow time -----
        IntVar[][] all_end_times = new IntVar[nb_data][];
        for (int i = 0; i < nb_data; i++) {all_end_times[i] = new IntVar[works[i].length*nb_nodes];}

        IntVar[] all_flows = new IntVar[nb_data];
        for (int i = 0; i < nb_data; i++) {
            IntVar start_time = model.intVar(starting_times[i]*(-1));
            int k = 0;
            for (Main.WorkEntry we : workTasks) {
                if (we.dataIndex == i) {
                    IntVar tmp_end = model.intVar(0, makespan);
                    //IntVar J = model.intVar(1);
                    model.times(we.height, we.task.getEnd(),tmp_end).post();
                    all_end_times[i][k] =  tmp_end;
                    k++;
                }
            }
            IntVar end_time = model.intVar(0,makespan);
            model.max(end_time, all_end_times[i]).post();
            IntVar flow = model.intVar(0, makespan);
            IntVar[] to_sum = new IntVar[2];
            to_sum[0] = start_time;
            to_sum[1] = end_time;
            model.sum(to_sum,"=",flow).post();
            all_flows[i] = flow;
        }
        IntVar maxFlowTime = model.intVar("max_flow_time", 0, makespan);
        model.max(maxFlowTime,  all_flows).post();
        model.setObjective(false, maxFlowTime);


        // SOLVER & strategy: branch first on binary placement vars (heights), then on makespan

        // 1) Build prioritized decision var list: all transfer heights, all work heights, then makespan
        List<IntVar> dv = new ArrayList<>();

        for(int j = 0; j < nb_nodes; j++) for (int i = 0; i < nb_data; i++) dv.add(transferHeights[j][i]);
        for (Main.WorkEntry we : workTasks) dv.add(we.height);
        dv.add(maxFlowTime);

        List<IntVar> vars = new ArrayList<>();//IntVar[] vars = new IntVar[workTasks.size()+];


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

        for(int j = 0; j < nb_nodes; j++) for (int i = 0; i < nb_data; i++) vars.add(transferHeights[j][i]);
        for(int j = 0; j < nb_nodes; j++) for (int i = 0; i < nb_data; i++) vars.add(transferHeights[j][i]);

        vars.add(maxFlowTime);

        //----- SOLVER -----
        Solver solver = model.getSolver();
        solver.showShortStatistics();
        solver.limitTime("3600s");
        boolean found = false;

        // 2) Set a concrete search strategy (branch on binary placement vars first). minDomLBSearch is a good general-purpose heuristic (min domain, choose LB).
        IntVar[] searchVars = vars.toArray(new IntVar[0]);
        solver.setSearch(minDomLBSearch(searchVars));



        List<TransferConfig> transfersList = new ArrayList<>();
        List<WorkConfig> worksList = new ArrayList<>();

        while (solver.solve()) {

            found = true;
            System.out.println("Solution found with max Flow Time = " + maxFlowTime.getValue());

            transfersList.clear();
            worksList.clear();

            for (int j = 0; j < nb_nodes; j++) {
                //System.out.println("Node " + j + ":");
                for (int i = 0; i < nb_data; i++) {
                    if (transferHeights[j][i].getValue() == 1) {
                        System.out.println("  Data " + i + " transferred from "
                                + transferTasks[j][i].getStart() + " to "
                                + transferTasks[j][i].getDuration());

                        //TransferConfig tmp_transfer = new TransferConfig(i,transferTasks[j][i].getStart().getValue(),transferTasks[j][i].getEnd().getValue(), j );
                        //transfersList.add(tmp_transfer);
                    }
                }

                for (Main.WorkEntry we : workTasks) {
                    if (we.nodeIndex == j && we.height.getValue() == 1) {
                        System.out.println("  Work " + we.workIndex + " of Data " + we.dataIndex
                                + " processed from " + we.task.getStart() + " to " + we.task.getDuration());

                        //WorkConfig tmp_work = new WorkConfig(we.workIndex, we.dataIndex,we.task.getStart().getValue(),we.task.getEnd().getValue(),j);
                        //worksList.add(tmp_work);
                    }

                }
            }
            System.out.println();
        }
        if (!found) {
            System.out.println("No solution found");
        }

        SchedulingResult result = new SchedulingResult(transfersList, worksList);

        return result;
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

