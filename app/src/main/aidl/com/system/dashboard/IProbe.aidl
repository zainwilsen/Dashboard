package com.system.dashboard;
import com.system.dashboard.IReading;
interface IProbe {
    oneway void destroy() = 16777114;
    oneway void sample(boolean thermal, IReading listener) = 1;
    oneway void processes(IReading listener) = 2;
    oneway void memory(boolean detailed, IReading listener) = 3;
}
