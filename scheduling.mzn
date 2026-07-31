% Bag of Tasks SchedulingV1 Model in MiniZinc
% Converted from Java Choco Solver implementation

include "globals.mzn";

% ============= PARAMETERS =============

% Number of nodes and data items
int: nb_nodes;
int: nb_data;

% Data sizes (in MB)
array[1..nb_data] of int: data_sizes;

% Number of works per data item
array[1..nb_data] of int: nb_works;

% Work amounts (flattened array with offsets)
int: total_works = sum(nb_works);
array[1..total_works] of int: works_flat;
array[1..nb_data] of int: works_offset; % Starting index for each data's works

% Node characteristics
array[1..nb_nodes] of int: bandwidths;     % MB/s
array[1..nb_nodes] of float: cpus;         % CPU units/s

% Starting times for each data
array[1..nb_data] of int: starting_times;

% Upper bound on makespan
int: makespan;

% CPU unit scaling factor
int: CPU_UNIT = 1;

% ============= HELPER FUNCTIONS =============

% Get work amount for data i, work k
function int: get_work(int: i, int: k) = 
  works_flat[works_offset[i] + k];

% Calculate transfer duration for data i on node j
function int: transfer_duration(int: i, int: j) =
  ceil(int2float(data_sizes[i]) / int2float(bandwidths[j]));

% Calculate work duration for data i, work k on node j
function int: work_duration(int: i, int: k, int: j) =
  floor(int2float(get_work(i, k)) * cpus[j]) * CPU_UNIT;

% ============= DECISION VARIABLES =============

% Transfer variables: for each node and data
array[1..nb_nodes, 1..nb_data] of var 0..makespan: transfer_start;
array[1..nb_nodes, 1..nb_data] of var 0..makespan: transfer_end;
array[1..nb_nodes, 1..nb_data] of var 0..1: transfer_height;

% Work variables: for each node, data, and work index
array[1..nb_nodes, 1..nb_data, 1..max(nb_works)] of var 0..makespan: work_start;
array[1..nb_nodes, 1..nb_data, 1..max(nb_works)] of var 0..makespan: work_end;
array[1..nb_nodes, 1..nb_data, 1..max(nb_works)] of var 0..1: work_height;

% Objective variable
var 0..makespan: objective_value;

% ============= CONSTRAINTS =============

% 1. Transfer task consistency: end = start + duration
constraint forall(j in 1..nb_nodes, i in 1..nb_data) (
  transfer_end[j,i] = transfer_start[j,i] + transfer_duration(i, j)
);

% 2. Transfer start time must respect data starting time
constraint forall(j in 1..nb_nodes, i in 1..nb_data) (
  transfer_start[j,i] >= starting_times[i]
);

% 3. Work task consistency: end = start + duration (only if work exists)
constraint forall(j in 1..nb_nodes, i in 1..nb_data, k in 1..nb_works[i]) (
  work_end[j,i,k] = work_start[j,i,k] + work_duration(i, k, j)
);

% 4. Work start time must respect data starting time
constraint forall(j in 1..nb_nodes, i in 1..nb_data, k in 1..nb_works[i]) (
  work_start[j,i,k] >= starting_times[i]
);

% 5. Cumulative constraint for transfers on each node (capacity = 1)
constraint forall(j in 1..nb_nodes) (
  cumulative(
    [transfer_start[j,i] | i in 1..nb_data],
    [transfer_duration(i, j) | i in 1..nb_data],
    [transfer_height[j,i] | i in 1..nb_data],
    1
  )
);

% 6. At least one transfer per data item
constraint forall(i in 1..nb_data) (
  sum(j in 1..nb_nodes)(transfer_height[j,i]) >= 1
);

% 7. Work can start only after corresponding transfer finishes
constraint forall(j in 1..nb_nodes, i in 1..nb_data, k in 1..nb_works[i]) (
  work_start[j,i,k] >= transfer_end[j,i]
);

% 8. Regular constraint: pattern (0*)|(10*1+0*)
%    If transfer happens on a node, at least one work must happen
%    Works can only happen if transfer happened
constraint forall(j in 1..nb_nodes, i in 1..nb_data) (
  forall(k in 1..nb_works[i]) (
    work_height[j,i,k] <= transfer_height[j,i]
  )
);

constraint forall(j in 1..nb_nodes, i in 1..nb_data) (
  transfer_height[j,i] <= sum(k in 1..nb_works[i])(work_height[j,i,k])
);

% 9. Cumulative constraint for works on each node (capacity = 1)
constraint forall(j in 1..nb_nodes) (
  let {
    array[int] of var int: all_starts = 
      [work_start[j,i,k] | i in 1..nb_data, k in 1..nb_works[i]],
    array[int] of int: all_durations = 
      [work_duration(i,k,j) | i in 1..nb_data, k in 1..nb_works[i]],
    array[int] of var int: all_heights = 
      [work_height[j,i,k] | i in 1..nb_data, k in 1..nb_works[i]]
  } in
  cumulative(all_starts, all_durations, all_heights, 1)
);

% 10. Each work must be executed exactly once (across all nodes)
constraint forall(i in 1..nb_data, k in 1..nb_works[i]) (
  sum(j in 1..nb_nodes)(work_height[j,i,k]) = 1
);

% ============= OBJECTIVE =============

% Maximum Flow Time objective
% Flow time for data i = (completion time of data i) - (starting time of data i)

array[1..nb_data] of var 0..makespan: completion_time;
array[1..nb_data] of var 0..makespan: flow_time;

% Completion time is the maximum end time of all works for that data
constraint forall(i in 1..nb_data) (
  completion_time[i] = max(j in 1..nb_nodes, k in 1..nb_works[i])(
    work_height[j,i,k] * work_end[j,i,k]
  )
);

% Flow time calculation
constraint forall(i in 1..nb_data) (
  flow_time[i] = completion_time[i] - starting_times[i]
);

% Objective: minimize maximum flow time
constraint objective_value = max(flow_time);

solve minimize objective_value;

% ============= OUTPUT =============

output [
  "Max Flow Time: ", show(objective_value), "\n\n",
  "=== TRANSFERS ===\n"
] ++
[
  if fix(transfer_height[j,i]) = 1 then
    "Data " ++ show(i) ++ " on Node " ++ show(j) ++ 
    ": [" ++ show(fix(transfer_start[j,i])) ++ 
    ", " ++ show(fix(transfer_end[j,i])) ++ "]\n"
  else "" endif
  | j in 1..nb_nodes, i in 1..nb_data
] ++
["\n=== WORKS ===\n"] ++
[
  if k <= nb_works[i] /\ fix(work_height[j,i,k]) = 1 then
    "Data " ++ show(i) ++ " Work " ++ show(k) ++ " on Node " ++ show(j) ++ 
    ": [" ++ show(fix(work_start[j,i,k])) ++ 
    ", " ++ show(fix(work_end[j,i,k])) ++ "]\n"
  else "" endif
  | j in 1..nb_nodes, i in 1..nb_data, k in 1..max(nb_works)
] ++
["\n=== FLOW TIMES ===\n"] ++
[
  "Data " ++ show(i) ++ ": " ++ show(fix(flow_time[i])) ++ 
  " (start: " ++ show(starting_times[i]) ++ 
  ", end: " ++ show(fix(completion_time[i])) ++ ")\n"
  | i in 1..nb_data
];
