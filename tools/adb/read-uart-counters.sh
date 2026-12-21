#!/system/bin/sh

# Read the i.MX driver's procfs counters. No serial device node is opened.
proc_uart=/proc/tty/driver/IMX-uart
if [ ! -r "$proc_uart" ]; then
    echo "i.MX UART counters unavailable: $proc_uart" >&2
    exit 1
fi
cat "$proc_uart" || exit 1
echo "Termios is not exposed by this procfs file."
