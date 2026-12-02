NAUTIGUARD – IoT Based Environmental Monitoring and Safety System

Project Overview

NAUTIGUARD is an IoT-based environmental monitoring and safety system using ESP32. It monitors environmental conditions and detects dangerous situations in real time.

Technologies Used

- ESP32
- DHT11 Temperature and Humidity Sensor
- MQ2 Gas Sensor
- Flame Sensor
- Java Server
- MySQL Database
- Docker

Features

- Real-time temperature and humidity monitoring
- Gas leakage detection
- Flame detection
- Wi-Fi-based data communication
- MySQL database storage
- Dashboard for monitoring sensor data
- Safety alerts

Project Structure

- "database/" – Database files and SQL queries
- "docs/" – Project documentation and diagrams
- "firmware/" – ESP32 firmware programs
- "java/" – Java server source code

How It Works

The ESP32 collects sensor readings and sends the data through Wi-Fi to the Java server. The server stores the readings in the MySQL database. The dashboard displays the sensor information and safety status.

Project Setup

1. Install Docker Desktop.
2. Open the project folder.
3. Configure the required environment variables in the ".env" file.
4. Run the Docker Compose configuration.
5. Connect the ESP32 to the configured Wi-Fi network.
6. Open the dashboard to monitor sensor readings.

Project Status

Project files uploaded to GitHub. Docker-based setup completed.

Author

Yugashree R

License

This project is created for educational purposes.
