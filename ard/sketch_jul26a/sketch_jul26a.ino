#include <BLEDevice.h>
#include <BLEUtils.h>
#include <BLEScan.h>
#include <BLEAdvertisedDevice.h>


String knownBLEAddresses[] = {"aa:bc:cc:dd:ee:ee", "54:2c:7b:87:71:a2"};
int RSSI_THRESHOLD = -55;
bool device_found;
int scanTime = 5; //In seconds
BLEScan* pBLEScan;


class MyAdvertisedDeviceCallbacks: public BLEAdvertisedDeviceCallbacks {
    void onResult(BLEAdvertisedDevice advertisedDevice) {
      for (int i = 0; i < (sizeof(knownBLEAddresses) / sizeof(knownBLEAddresses[0])); i++)
      {
        //Uncomment to Enable Debug Information
        Serial.println("*************Start**************");
        Serial.println(sizeof(knownBLEAddresses));
        Serial.println(sizeof(knownBLEAddresses[0]));
        Serial.println(sizeof(knownBLEAddresses)/sizeof(knownBLEAddresses[0]));
        Serial.println(advertisedDevice.getAddress().toString().c_str());
        Serial.println(knownBLEAddresses[i].c_str());
        Serial.println("*************End**************");
        if (strcmp(advertisedDevice.getAddress().toString().c_str(), knownBLEAddresses[i].c_str()) == 0)#проверка на новость устройства
                        {
          device_found = true;
                          break;
                        }
        else
          device_found = false;
      }
      Serial.printf("Advertised Device: %s \n", advertisedDevice.toString().c_str());
    }
};

void setup() {
  Serial.begin(115200); //Enable UART on ESP32
  Serial.println("Scanning..."); // Print Scanning
  pinMode(LED_BUILTIN, OUTPUT); //режим работы контакта BUILTIN_LED на вывод данных
  BLEDevice::init("");
  pBLEScan = BLEDevice::getScan(); //создаем новое сканирование
  pBLEScan->setAdvertisedDeviceCallbacks(new MyAdvertisedDeviceCallbacks()); //Init Callback Function (инициализируем функцию обратного вызова)
  pBLEScan->setActiveScan(true); //active scan uses more power, but get results faster
  pBLEScan->setInterval(100); // устанавливаем интервал сканирования
  pBLEScan->setWindow(99);  // устанавливаем окно сканирования, менее или равно значению setInterval

}

void loop() {
  // put your main code here, to run repeatedly:
  BLEScanResults foundDevices = pBLEScan->start(scanTime, false);
  for (int i = 0; i < foundDevices.getCount(); i++)
  {
    BLEAdvertisedDevice device = foundDevices.getDevice(i);
    int rssi = device.getRSSI();
    Serial.print("RSSI: ");
    Serial.println(rssi);
    if (rssi > RSSI_THRESHOLD && device_found == true)
      Serial.printf("Advertised Device: %s \n", advertisedDevice.toString().c_str());
    }
    else
      Serial.printf("!!Advertised Device: %s \n", advertisedDevice.toString().c_str());
    }
  }
  pBLEScan->clearResults();   // delete results fromBLEScan buffer to release memory

}
