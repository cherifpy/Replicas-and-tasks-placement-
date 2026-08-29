//TIP To <b>Run</b> code, press <shortcut actionId="Run"/> or
// click the <icon src="AllIcons.Actions.Execute"/> icon in the gutter.

import org.chocosolver.solver.*;
import org.chocosolver.solver.variables.IntVar;
import org.chocosolver.solver.variables.Task;

import org.chocosolver.solver.Model;
import org.json.JSONArray;
import org.json.JSONObject;

import java.io.*;
import java.util.*;
import java.util.logging.Level;
import java.util.logging.Logger;



public class Main {

    static class WorkEntry {
        public Task task;
        public int dataIndex;
        public int nodeIndex;
        public int workIndex;
        public IntVar height;

        public WorkEntry(Task task, int dataIndex, int nodeIndex, int workIndex, IntVar height) {
            this.task = task;
            this.dataIndex = dataIndex;
            this.nodeIndex = nodeIndex;
            this.workIndex = workIndex;
            this.height = height;
        }
    }

    public static class Config {
        public int totalNbComputeNodes;
        public boolean sameStartingTime;
        public double lambdaRate;
        public String jobsFilePath;
    }

    public static class Job {
        public int datasetSize;
        public int nbTasks;
        public int taskDuration;
        public int taskType;
        public int arrivingTime;
    }

    public static class NodeConfig {
        public int bandwidth;
        public double computationNodes;
        public double energyConsumption;
        public int storageCapacity;

        public NodeConfig(int bw, double cpu, double energy) {
            this(bw, cpu, energy, Integer.MAX_VALUE / 2);
        }

        public NodeConfig(int bw, double cpu, double energy, int storageCapacity) {
            this.bandwidth = bw;
            this.computationNodes = cpu;
            this.energyConsumption = energy;
            this.storageCapacity = storageCapacity;
        }
    }

    public static void writeWorkConfigCSVV1(List<SchedulingV1.WorkConfig> works, String path) throws Exception {
        FileWriter writer = new FileWriter(path);
        // Header
        writer.write("task_index,job_index,start_time,end_time,node_index\n");
        // Rows
        for (SchedulingV1.WorkConfig w : works) {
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

    public static void writeWorkConfigCSV(List<SchedulingWithDiffN.WorkConfig> works, String path) throws Exception {
        FileWriter writer = new FileWriter(path);
        // Header
        writer.write("task_index,job_index,start_time,end_time,node_index\n");
        // Rows
        for (SchedulingWithDiffN.WorkConfig w : works) {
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

    public static List<String> readLines(String path) throws Exception {
        List<String> lines = new ArrayList<>();
        BufferedReader br = new BufferedReader(new FileReader(path));
        String line;
        while ((line = br.readLine()) != null) {
            lines.add(line);
        }
        br.close();
        return lines;
    }

    public static List<NodeConfig> loadNodeConfigCSV(String path) throws Exception {
        List<String> lines = readLines(path);
        List<NodeConfig> list = new ArrayList<>();

        // Skip header (line 0)
        for (int i = 1; i < lines.size(); i++) {
            String[] parts = lines.get(i).split(",");

            int bw = Integer.parseInt(parts[0]);
            double cpu = Double.parseDouble(parts[1]);
            double energy = Double.parseDouble(parts[2]);
            int storage = parts.length >= 4 ? Integer.parseInt(parts[3]) : Integer.MAX_VALUE / 2;

            list.add(new NodeConfig(bw, cpu, energy, storage));
        }

        return list;
    }

    /* ============================================================
        =================   GENERATE INFRA   ========================
        ============================================================ */
    public static List<NodeConfig> generateHeterogeneousInfrastructureEquilibre(Config config) {

        int nbNode = config.totalNbComputeNodes;

        Map<Integer, Double> proportions = Map.of(
                0, 0.30,
                1, 0.30,
                2, 0.20,
                3, 0.20
        );

        Map<Integer, Map<String, double[]>> cats = new HashMap<>();
        cats.put(0, Map.of("VCPU", new double[]{1, 5.1}, "BW", new double[]{12, 128}));
        cats.put(1, Map.of("VCPU", new double[]{6, 10}, "BW", new double[]{12, 128}));
        cats.put(2, Map.of("VCPU", new double[]{1, 5.1}, "BW", new double[]{600, 800}));
        cats.put(3, Map.of("VCPU", new double[]{6, 10}, "BW", new double[]{600, 800}));

        Random random = new Random(42);
        List<NodeConfig> nodes = new ArrayList<>();

        for (int cat = 0; cat < 4; cat++) {
            int count = (int) (proportions.get(cat) * nbNode);

            for (int i = 0; i < count; i++) {
                double vcpu = cats.get(cat).get("VCPU")[0] +
                        random.nextDouble() * (cats.get(cat).get("VCPU")[1] - cats.get(cat).get("VCPU")[0]);

                int bw = (int) (cats.get(cat).get("BW")[0] +
                        random.nextDouble() * (cats.get(cat).get("BW")[1] - cats.get(cat).get("BW")[0]));

                double energy = 0.1 + random.nextDouble() * (2.1 - 0.1);

                nodes.add(new NodeConfig(bw, vcpu, energy));
            }
        }

        return nodes;
    }

    /* ============================================================
       ======================   SCHEDULER   ========================
       ============================================================ */


    /* ============================================================
       ========================= MAIN ==============================
       ============================================================ */

    private static final Logger logger = Logger.getLogger(Main.class.getName());

    public static String toJsonArray(List<?> list) {
        StringBuilder sb = new StringBuilder();
        sb.append("[\n");

        for (int i = 0; i < list.size(); i++) {
            Object val = list.get(i);

            if (val instanceof Number) {
                sb.append("  ").append(val);
            } else {
                sb.append("  \"").append(val.toString()).append("\"");
            }

            if (i < list.size() - 1) sb.append(",");
            sb.append("\n");
        }

        sb.append("]");
        return sb.toString();
    }

    public static void writeTextFile(String path, String content) throws Exception {
        java.nio.file.Files.write(
                java.nio.file.Paths.get(path),
                content.getBytes()
        );
    }


    public static String readFile(String path) throws Exception {
        return new String(java.nio.file.Files.readAllBytes(java.nio.file.Paths.get(path)));
    }

    public static void main(String args[]) throws Exception {


        // Fichiers utilisés (vous pouvez modifier comme vous voulez)
        String configPath = "config.json";

        // Configure logging
        Logger root = Logger.getLogger("");
        root.setLevel(Level.INFO);

        Random random = new Random(42);

        // ---- Load config JSON manually ----
        String configText = readFile(configPath);
        JSONObject configJson = new JSONObject(configText);

        Config config = new Config();
        config.totalNbComputeNodes = configJson.getInt("total_nb_compute_nodes");
        config.sameStartingTime = configJson.getBoolean("same_starting_time");
        config.lambdaRate = configJson.getDouble("lambda_rate");

        // ---- Load jobs JSON manually ----
        int nb_j = 5;
        int nb_n = 10;
        int lambda_ = 100;

        //{10,50,100},{5,10,100},{20,50,100},{20,100,100},{50,100,100},
        //{10,50,10},{5,10,10},{20,50,10},{20,100,10},{50,100,10}
        int[][] combi = {
                {100,100,100},
                //{100,100,100},
                //{5,10,100},
                //{50,100,100},
                //{20,100,100},
                //{20,50,100},
                //{10,50,100},
                //{5,10,100},
        };

        for(int t=0; t < 1; t++){

            nb_j = combi[t][0];
            nb_n = combi[t][1];
            lambda_ = combi[t][2]; //Integer.parseInt(args[0]);
            String instance = "inst1-"+nb_j+"j-"+nb_n+"Nodes";//args[0];//


            //config.jobsFilePath = "workloads/jobs-a-a-20.json";
            config.jobsFilePath = "workloads-"+lambda_ + File.separator + instance + File.separator + "jobs.json";
            String jobsText = readFile(config.jobsFilePath);

            JSONArray jobsArray = new JSONArray(jobsText);
            List<Job> jobs = new ArrayList<>();

            for (int i = 0; i < jobsArray.length(); i++) {
                JSONObject j = jobsArray.getJSONObject(i);

                Job job = new Job();
                job.datasetSize = j.getInt("dataset_size");
                job.nbTasks = j.getInt("nb_tasks");
                job.taskDuration = j.getInt("task_duration");
                //job.taskType = j.getInt("type");
                job.arrivingTime = (int) j.getDouble("arriving_time");
                jobs.add(job);
            }

            int nbData = jobs.size();
            int[] data_sizes = new int[nbData];
            int[][] works = new int[nbData][];
            int[] jobs_type = new int[nbData];
            //jobs.sort((j1,j2) -> Integer.compare(j2.nbTasks, j1.nbTasks));
            int ii = 0;
            for (Job job : jobs) {
                data_sizes[ii] = job.datasetSize;
                jobs_type[ii] = job.taskType;
                List<Integer> tasks = new ArrayList<>();
                for (int i = 0; i < job.nbTasks; i++) {
                    tasks.add(job.taskDuration);
                }
                works[ii] = tasks.stream().mapToInt(Integer::intValue).toArray();
                ii++;
            }
            // Generate infra
            //List<NodeConfig> nodes = generateHeterogeneousInfrastructureEquilibre(config);
            //nodes.sort((n1, n2) -> Integer.compare(n2.bandwidth, n1.bandwidth));
            List<NodeConfig> nodes = loadNodeConfigCSV(
                    java.nio.file.Paths.get("workloads-"+lambda_ + File.separator + instance + File.separator + "infrastructure.csv").toAbsolutePath().toString());
            //"/Users/cherif/Documents/Traveaux/CSPModel/results-using-CSP/offline-mode/nodes_config.csv");

            int[] bandwidths = new int[nodes.size()];
            double[] cpus = new double[nodes.size()];

            int[] storage_capacity = new int[nodes.size()];
            for (int i = 0; i < nodes.size(); i++) {
                NodeConfig node = nodes.get(i);
                bandwidths[i] = node.bandwidth;
                cpus[i] = node.computationNodes;
                storage_capacity[i] = node.storageCapacity;
            }

            int[] starting_times = new int[nbData];
            if (config.sameStartingTime) {
                for (int i = 0; i < nbData; i++) {
                    starting_times[i] = 0;
                    System.out.println("Job " + i + " Start at time: " + starting_times[i]);
                }
            } else {
                double s = 0;
                //starting_times = new int[]{40, 41, 54, 64, 118, 163, 252, 256, 277, 279, 289, 317, 318, 327, 369, 400, 410, 446, 512, 512};
                //for(int x: starting_times) System.out.println("Job "+nodes.size()+" Start at time: "+x);
                //starting_times = new int[]{40, 41, 54, 64, 118, 163, 252, 256, 277, 279, 289, 317, 318, 327, 369, 400, 410, 446, 512, 512, 578, 626, 642, 649, 775, 792, 795, 800, 875, 912, 978, 1030, 1061, 1205, 1224, 1256, 1327, 1366, 1445, 1479, 1528, 1530, 1540, 1554, 1557, 1568, 1572, 1585, 1626, 1644};
            /*for (int i = 0; i < nbData; i++) {
                s += -Math.log(1 - random.nextDouble()) * config.lambdaRate;
                starting_times[i] = (int) s;
                System.out.println("Job "+i+" Start at time: "+ starting_times[i]);
            }*/
                for (int i = 0; i < nbData; i++) {
                    starting_times[i] = jobs.get(i).arrivingTime;
                }
            }


            /// Call scheduler
            if (Objects.equals("0", "0")) {
                SchedulingV1.SchedulingResult result = SchedulingV1.runScheduler(
                        //SchedulingWithDiffN.SchedulingResult result = SchedulingWithDiffN.runScheduler(
                        nodes.size(), nbData, data_sizes, works, jobs_type, bandwidths, cpus, starting_times,
                        //5, 3, data_sizes, works, jobs_type, bandwidths, cpus, starting_times,
                        null, 0, true
                );
                //String basePath = "/Users/cherif/Documents/Traveaux/Flowtime 2/results-"+lambda_+ File.separator + instance;
                //writeWorkConfigCSV(result.worksExec,basePath + "/works_exec_solution.csv" );
                //SchedulingV1.writeTransferConfigCSV(result.transfers, basePath + "/transfers_solution.csv");
                //writeWorkConfigCSV(result.worksExec,basePath + "/works_exec_solution.csv" );
            } else if (Objects.equals("1", "1")) {
                //Scheduling.SchedulingResult result = Scheduling.runScheduler(
                SchedulingWithDiffN.SchedulingResult result = SchedulingWithDiffN.runScheduler(
                        nodes.size(), nbData, data_sizes, works, jobs_type, bandwidths, cpus, storage_capacity, starting_times,
                        //5, 3, data_sizes, works, jobs_type, bandwidths, cpus, starting_times,
                        null, 0, true, lambda_, instance);


                String basePath = "/Users/cherif/Documents/Traveaux/Flowtime 2/results-"+lambda_+ File.separator + instance;
                //String basePath = "/csimohammed/javaCSP/Flowtime 2/results-"+lambda_+ File.separator + instance;
                // ---- Pure Java JSON saving ----
                //String worksJson = toJsonArray(result.worksExec);
                //String transfersJson = toJsonArray(result.transfers);
                //System.out.println(""+result.worksExec);
                writeWorkConfigCSV(result.worksExec,basePath + "/works_exec_solution.csv" );
                SchedulingV1.writeTransferConfigCSV(result.transfers, basePath + "/transfers_solution.csv");

            } else {
                Model[] models = new Model[4];
                SchedulingV1.runScheduler(
                        //SchedulingWithDiffN.SchedulingResult result = SchedulingWithDiffN.runScheduler(
                        nodes.size(), nbData, data_sizes, works, jobs_type, bandwidths, cpus, starting_times,
                        models, 0, false);
                SchedulingWithDiffN.runScheduler(
                        //SchedulingWithDiffN.SchedulingResult result = SchedulingWithDiffN.runScheduler(
                        nodes.size(), nbData, data_sizes, works, jobs_type, bandwidths, cpus, storage_capacity, starting_times,
                        models, 1, false, lambda_, instance);
                //5, 1, data_sizes, works, jobs_type, bandwidths, cpus, starting_times
                SchedulingWithDiffN.runScheduler(
                        nodes.size(), nbData, data_sizes, works, jobs_type, bandwidths, cpus, storage_capacity, starting_times,
                        models, 2, false, lambda_, instance
                        //5, 1, data_sizes, works, jobs_type, bandwidths, cpus, starting_times
                );
                SchedulingWithDiffN.runScheduler(
                        nodes.size(), nbData, data_sizes, works, jobs_type, bandwidths, cpus, storage_capacity, starting_times,
                        models, 3, false, lambda_, instance
                        //5, 1, data_sizes, works, jobs_type, bandwidths, cpus, starting_times
                );
                ParallelPortfolio portfolio = new ParallelPortfolio();
                portfolio.addModel(models[0], true, true);
                portfolio.addModel(models[1], true, false);
                portfolio.addModel(models[2], true, false);
                portfolio.addModel(models[3], true, false);
                while (portfolio.solve()) ;
            }
            logger.info("Terminé.");
        }
    }
}

